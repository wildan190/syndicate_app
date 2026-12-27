defmodule SyndicCore.Rooms do
  @moduledoc """
  Abstraksi "ruang percakapan" di atas dua wadah domain:

    * `"circle"` -> chat GRUP (tabel `circles`, keanggotaan `circle_members`).
    * `"direct"` -> chat 2 orang (tabel `direct_chats`).

  Dipakai Relay (pesan/ACK/hapus), Phoenix Channel, Media presign, dan consumer
  realtime agar kedua jenis ruang bersama satu alur pesan tanpa saling mencampur
  istilah domain: circle memang hanya grup.
  """

  alias SyndicCore.{Circles, Directs, Repo}

  @type t :: %{type: String.t(), id: String.t(), owner_id: String.t() | nil}

  @doc """
  Resolusi + otorisasi ruang untuk `user`. Mengembalikan `{:ok, room}` bila user
  berhak mengakses ruang itu, selain itu `{:error, :not_found | :forbidden}`.
  """
  def resolve("circle", circle_id, %{id: user_id}) do
    case Circles.get_circle(circle_id) do
      nil ->
        {:error, :not_found}

      circle ->
        if Circles.member?(circle.id, user_id) do
          {:ok, %{type: "circle", id: circle.id, owner_id: circle.owner_id}}
        else
          {:error, :forbidden}
        end
    end
  end

  def resolve("direct", direct_id, %{id: user_id}) do
    if Directs.allowed_participant?(direct_id, user_id) do
      {:ok, %{type: "direct", id: direct_id, owner_id: nil}}
    else
      case Repo.get(SyndicCore.Directs.DirectChat, direct_id) do
        nil -> {:error, :not_found}
        _ -> {:error, :forbidden}
      end
    end
  end

  def resolve(_, _, _), do: {:error, :not_found}

  @doc "Topik Phoenix Channel untuk ruang (dipakai juga sebagai topik broadcast)."
  def topic(%{type: type, id: id}), do: "#{type}:#{id}"

  @doc "True bila `user_id` anggota ruang (anggota grup / peserta direct)."
  def member_of?("circle", circle_id, user_id), do: Circles.member?(circle_id, user_id)
  def member_of?("direct", direct_id, user_id), do: Directs.participant?(direct_id, user_id)
  def member_of?(_, _, _), do: false

  @doc """
  True bila `actor_id` boleh menghapus pesan milik ruang: pengirim pesan,
  pemilik circle (grup), atau peserta chat direct.
  """
  def can_moderate?(%{type: "circle", owner_id: owner_id}, sender_id, actor_id) do
    actor_id == sender_id or actor_id == owner_id
  end

  def can_moderate?(%{type: "direct"}, sender_id, actor_id) do
    actor_id == sender_id
  end
end
