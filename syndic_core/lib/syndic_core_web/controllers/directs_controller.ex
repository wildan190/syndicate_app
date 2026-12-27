defmodule SyndicCoreWeb.DirectsController do
  @moduledoc """
  Chat pribadi (2 orang). Terpisah dari circles: `POST /api/directs` memastikan
  percakapan dengan target user ada (idempoten), `GET /api/directs` mengembalikan
  daftar chat beserta info peer yang sudah disaring privacy.
  """

  use SyndicCoreWeb, :controller

  alias SyndicCore.Directs
  alias SyndicCore.Privacy
  alias SyndicCoreWeb.ErrorJSON

  def index(conn, _params) do
    viewer = conn.assigns.current_user

    directs =
      Directs.list_user_directs(viewer)
      |> Enum.map(fn chat ->
        peer = if chat.user_a_id == viewer.id, do: chat.user_b, else: chat.user_a

        %{
          id: chat.id,
          peer:
            if peer do
              Privacy.public_user(peer, viewer)
            else
              nil
            end,
          created_at: chat.inserted_at
        }
      end)

    json(conn, %{directs: directs})
  end

  def create(conn, %{"target_user_id" => target_user_id}) do
    viewer = conn.assigns.current_user

    case Directs.ensure_direct_chat(viewer, target_user_id) do
      {:ok, chat} ->
        peer = if chat.user_a_id == viewer.id, do: chat.user_b, else: chat.user_a

        json(conn, %{
          direct: %{
            id: chat.id,
            peer:
              if peer do
                Privacy.public_user(peer, viewer)
              else
                nil
              end,
            created_at: chat.inserted_at
          }
        })

      {:error, :cannot_chat_with_self} ->
        conn |> put_status(:unprocessable_entity) |> json(%{error: "cannot_chat_with_self"})

      {:error, :not_found} ->
        conn |> put_status(:not_found) |> json(%{error: "user_not_found"})

      {:error, :contact_required} ->
        conn |> put_status(:forbidden) |> json(%{error: "accepted_contact_required"})

      {:error, %Ecto.Changeset{} = changeset} ->
        conn
        |> put_status(:unprocessable_entity)
        |> json(%{errors: ErrorJSON.translate_errors(changeset)})

      {:error, reason} ->
        conn |> put_status(:unprocessable_entity) |> json(%{error: inspect(reason)})
    end
  end

  def delete(conn, %{"id" => direct_id}) do
    case Directs.delete_direct(conn.assigns.current_user, direct_id) do
      {:ok, _chat} ->
        json(conn, %{success: true})

      {:error, :not_found} ->
        conn |> put_status(:not_found) |> json(%{error: "direct_chat_not_found"})

      {:error, :forbidden} ->
        conn |> put_status(:forbidden) |> json(%{error: "forbidden"})
    end
  end
end
