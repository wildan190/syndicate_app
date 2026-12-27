defmodule SyndicCore.Media do
  @moduledoc """
  Voice-note media pipeline (presigned URL + E2EE metadata).

  ============================ KONTRAK WIRE (porting iOS/klien lain) ===========
  Backend ini sengaja dibuat *client-agnostic*. Klien apa pun (Android sekarang,
  iOS nanti, Web) harus mengikuti kontrak di bawah. Tidak ada byte audio yang
  melewati server Elixir; server hanya (1) menandatangani URL dan (2) menyimpan
  metadata kecil pada pesan relay.

  ## 1. Format audio
    * Utama  : **Opus** dalam kontainer OGG  -> `audio/ogg`  (MediaRecorder.OutputFormat.OGG, ekstensi `.ogg`)
    * Fallback: **AAC** dalam kontainer MP4  -> `audio/mp4`  (`MediaRecorder.OutputFormat.MPEG_4`, ekstensi `.m4a`)
    * Jangan kirim PCM/WAV mentah.

  ## 2. Enkripsi (per-file, AES-256-GCM)
    * Algoritma : `AES/GCM/NoPadding`, kunci 256-bit (32 byte) acak per file.
    * IV/nonce  : 12 byte acak per file.
    * Tag GCM   : 128-bit, ditambahkan di akhir ciphertext (default JCE/CryptoKit).
    * Output blob = `ciphertext || tag`. Blob disimpan apa adanya (sudah terenkripsi),
      server TIDAK bisa mendekripsi.
    * Encode kunci & IV ke Base64 (no-wrap) sebelum dimasukkan ke metadata.

  ## 3. Metadata pesan (`kind = "voice"`)
      {
        "kind": "voice",
        "body": "Pesan Suara (0:14)",
        "metadata": {
          "storage_key": "media/voice/2026/12/<user_id>/<uuid>.enc",
          "media_key": "<base64 AES-256 key>",
          "iv": "<base64 12-byte nonce>",
          "duration_ms": 14500,
          "waveform": [12, 40, 85, 60, 22, 90, 45],
          "size_bytes": 58400,
          "mime_type": "audio/ogg"
        }
      }

    Catatan: `media_key` di sini = **kunci AES**, berbeda dari `media_key` media lama
    (yang berarti object key S3). `waveform` = 30..50 angka 0..100.

  ## 4. Alur klien (2 langkah)
    1. `POST /api/media/presign/upload  { "mime_type": "audio/ogg" }`
       -> `{ storage_key, upload_url, method: "PUT", expires_in }`
       Klien mengenkripsi byte audio, lalu `PUT upload_url` (body = ciphertext, header
       `Content-Type: application/octet-stream`).
    * Kedua langkah pesan memakai path sesuai jenis ruang:
      `POST /api/circles/:circle_id/messages` (grup) atau
      `POST /api/directs/:direct_id/messages` (chat 2 orang).

    Untuk memutar pesan masuk:
    1. `POST /api/media/presign/download { "storage_key": "..." }`
       -> `{ download_url, expires_in }` (hanya untuk peserta ruang terkait).
    2. Klien `GET download_url`, lalu dekripsi dengan `media_key` + `iv`.

  ## 5. Enkripsi transport
    Semua endpoint di atas memakai HTTPS/WSS (TLS). Server tetap memegang kunci AES
    (sesuai desain relay metadata), sehingga jaminan utama adalah blob tidak bisa
    dibaca server/biaya bandwidth nol, bukan zero-knowledge murni.
  ============================================================================
  """

  import Ecto.Query

  alias SyndicCore.Repo
  alias SyndicCore.Relay.Message
  alias SyndicCore.Storage.S3Client

  @voice_prefix "media/voice"
  @upload_expires_seconds 900
  @download_expires_seconds 900

  @doc """
  Menandatangani slot unggah voice note untuk `user`.
  Mengembalikan `{:ok, map}` atau `{:error, reason}`.
  """
  def presign_voice_upload(%{id: user_id}, params \\ %{}) do
    now = DateTime.utc_now()
    ext = voice_extension(Map.get(params, "mime_type"))

    key =
      "#{@voice_prefix}/#{now.year}/#{pad2(now.month)}/#{user_id}/#{Ecto.UUID.generate()}#{ext}"

    with {:ok, upload_url} <- S3Client.presign_put(key, @upload_expires_seconds) do
      {:ok,
       %{
         storage_key: key,
         upload_url: upload_url,
         method: "PUT",
         expires_in: @upload_expires_seconds
       }}
    end
  end

  @doc """
  Menandatangani URL unduh untuk `storage_key`, hanya bila `user` adalah peserta
  ruang (circle/grup atau direct chat) yang memuat pesan voice dengan storage_key
  tersebut.
  """
  def presign_download(%{id: _user_id} = user, storage_key) when is_binary(storage_key) do
    if can_access?(user, storage_key) do
      with {:ok, download_url} <- S3Client.presign_get(storage_key, @download_expires_seconds) do
        {:ok,
         %{
           storage_key: storage_key,
           download_url: download_url,
           expires_in: @download_expires_seconds
         }}
      end
    else
      {:error, :forbidden}
    end
  end

  def presign_download(_user, _storage_key), do: {:error, :bad_request}

  @doc "Menghapus blob voice note dari object storage. Idempoten."
  def delete_voice_blob(nil), do: :ok

  def delete_voice_blob(storage_key) when is_binary(storage_key),
    do: S3Client.delete_object(storage_key)

  # ---------------------------------------------------------------------------

  defp can_access?(%{id: user_id}, storage_key) do
    message =
      from(m in Message,
        where: fragment("?->>'storage_key' = ?", m.metadata, ^storage_key),
        select: %{room_type: m.room_type, room_id: m.room_id},
        limit: 1
      )
      |> Repo.one()

    case message do
      nil ->
        false

      %{room_type: room_type, room_id: room_id} ->
        SyndicCore.Rooms.member_of?(room_type, room_id, user_id)
    end
  end

  defp voice_extension(mime) when is_binary(mime) do
    cond do
      String.contains?(mime, "ogg") ->
        ".ogg"

      String.contains?(mime, "mp4") or String.contains?(mime, "m4a") or
          String.contains?(mime, "aac") ->
        ".m4a"

      true ->
        ".enc"
    end
  end

  defp voice_extension(_), do: ".enc"

  defp pad2(n), do: n |> Integer.to_string() |> String.pad_leading(2, "0")
end
