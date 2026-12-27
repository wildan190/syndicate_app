defmodule SyndicCoreWeb.MediaController do
  use SyndicCoreWeb, :controller

  alias SyndicCore.Media
  alias SyndicCore.Storage.S3Client

  @doc """
  Menandatangani slot unggah voice note (presigned PUT). Server tidak menyentuh byte.
  Body: `{ "mime_type": "audio/ogg" }`.
  """
  def presign_upload(conn, params) do
    case Media.presign_voice_upload(conn.assigns.current_user, params) do
      {:ok, slot} ->
        json(conn, slot)

      {:error, reason} ->
        conn
        |> put_status(:bad_gateway)
        |> json(%{error: "presign_failed", detail: inspect(reason)})
    end
  end

  @doc """
  Menandatangani URL unduh voice note (presigned GET), hanya untuk anggota circle terkait.
  Body: `{ "storage_key": "..." }`.
  """
  def presign_download(conn, %{"storage_key" => storage_key}) do
    case Media.presign_download(conn.assigns.current_user, storage_key) do
      {:ok, slot} ->
        json(conn, slot)

      {:error, :forbidden} ->
        conn |> put_status(:forbidden) |> json(%{error: "forbidden"})

      {:error, reason} ->
        conn
        |> put_status(:bad_gateway)
        |> json(%{error: "presign_failed", detail: inspect(reason)})
    end
  end

  def presign_download(conn, _params) do
    conn |> put_status(:bad_request) |> json(%{error: "storage_key is required"})
  end

  def upload(conn, %{"file" => %Plug.Upload{} = upload}) do
    user = conn.assigns.current_user

    with {:ok, binary} <- File.read(upload.path) do
      ext = Path.extname(upload.filename || "")
      safe_name = "#{Ecto.UUID.generate()}#{ext}"
      key = "syndic/#{user.id}/#{safe_name}"
      mime_type = upload.content_type || "application/octet-stream"

      case S3Client.put_object(key, binary, mime_type) do
        {:ok, _} ->
          json(conn, %{
            media: %{
              media_key: key,
              media_url: "/api/media/object/#{key}",
              file_name: upload.filename,
              mime_type: mime_type,
              size_bytes: byte_size(binary)
            }
          })

        {:error, reason} ->
          conn
          |> put_status(:bad_gateway)
          |> json(%{error: "object_storage_upload_failed", detail: inspect(reason)})
      end
    else
      {:error, reason} ->
        conn
        |> put_status(:unprocessable_entity)
        |> json(%{error: "file_read_failed", detail: inspect(reason)})
    end
  end

  def upload(conn, _params) do
    conn |> put_status(:bad_request) |> json(%{error: "multipart file field is required"})
  end

  def download(conn, %{"key" => key_parts}) when is_list(key_parts) do
    key = Enum.join(key_parts, "/")

    case S3Client.get_object(key) do
      {:ok, binary, content_type} ->
        conn
        |> put_resp_content_type(content_type)
        |> put_resp_header("cache-control", "private, max-age=31536000")
        |> send_resp(200, binary)

      {:error, {:s3_error, 404}} ->
        conn |> put_status(:not_found) |> json(%{error: "media_not_found"})

      {:error, reason} ->
        conn
        |> put_status(:bad_gateway)
        |> json(%{error: "object_storage_read_failed", detail: inspect(reason)})
    end
  end
end
