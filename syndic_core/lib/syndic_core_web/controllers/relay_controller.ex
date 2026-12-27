defmodule SyndicCoreWeb.RelayController do
  use SyndicCoreWeb, :controller

  alias SyndicCore.{Relay, Rooms}
  alias SyndicCore.Accounts.User
  alias SyndicCore.Directs.DirectChat
  alias SyndicCore.Repo
  alias SyndicCoreWeb.ErrorJSON

  # Pesan direct & circle berbagi alur yang sama; hanya prefiks path yang beda:
  # /api/circles/:id/... (grup) vs /api/directs/:id/... (chat 2 orang).

  def index(conn, %{"circle_id" => circle_id}) do
    render_messages(conn, Rooms.resolve("circle", circle_id, conn.assigns.current_user))
  end

  def index(conn, %{"direct_id" => direct_id}) do
    render_messages(conn, Rooms.resolve("direct", direct_id, conn.assigns.current_user))
  end

  defp render_messages(conn, resolved) do
    case resolved do
      {:ok, room} ->
        {:ok, messages} = Relay.list_pending_messages(conn.assigns.current_user, room)
        viewer = conn.assigns.current_user
        json(conn, %{messages: Enum.map(messages, &message_json(&1, viewer))})

      {:error, :not_found} ->
        conn |> put_status(:not_found) |> json(%{error: "room_not_found"})

      {:error, :forbidden} ->
        conn |> put_status(:forbidden) |> json(%{error: "forbidden"})
    end
  end

  def send_message(conn, %{"circle_id" => circle_id} = params) do
    dispatch_send(conn, "circle", circle_id, params)
  end

  def send_message(conn, %{"direct_id" => direct_id} = params) do
    dispatch_send(conn, "direct", direct_id, params)
  end

  defp dispatch_send(conn, room_type, room_id, params) do
    case Rooms.resolve(room_type, room_id, conn.assigns.current_user) do
      {:ok, room} ->
        case Relay.send_message(conn.assigns.current_user, room, params) do
          {:ok, msg} ->
            conn
            |> put_status(:created)
            |> json(%{message: message_json(msg, conn.assigns.current_user)})

          {:error, :forbidden} ->
            conn |> put_status(:forbidden) |> json(%{error: "forbidden"})

          {:error, %Ecto.Changeset{} = changeset} ->
            conn
            |> put_status(:unprocessable_entity)
            |> json(%{errors: ErrorJSON.translate_errors(changeset)})
        end

      {:error, :not_found} ->
        conn |> put_status(:not_found) |> json(%{error: "room_not_found"})

      {:error, :forbidden} ->
        conn |> put_status(:forbidden) |> json(%{error: "forbidden"})
    end
  end

  def ping(conn, %{"circle_id" => circle_id}) do
    dispatch_ping(conn, "circle", circle_id)
  end

  def ping(conn, %{"direct_id" => direct_id}) do
    dispatch_ping(conn, "direct", direct_id)
  end

  defp dispatch_ping(conn, room_type, room_id) do
    case Rooms.resolve(room_type, room_id, conn.assigns.current_user) do
      {:ok, room} ->
        case Relay.dispatch_ping(conn.assigns.current_user, room) do
          {:ok, msg} ->
            conn
            |> put_status(:created)
            |> json(%{
              ping: %{
                id: msg.id,
                room_type: msg.room_type,
                room_id: msg.room_id,
                sender_id: msg.sender_id,
                body: msg.body,
                inserted_at: msg.inserted_at
              }
            })

          {:error, :forbidden} ->
            conn |> put_status(:forbidden) |> json(%{error: "forbidden"})
        end

      {:error, :not_found} ->
        conn |> put_status(:not_found) |> json(%{error: "room_not_found"})

      {:error, :forbidden} ->
        conn |> put_status(:forbidden) |> json(%{error: "forbidden"})
    end
  end

  def ack(conn, %{"message_id" => message_id} = params) do
    ack_type = Map.get(params, "ack_type", "delivered")

    case Relay.ack_message(conn.assigns.current_user, message_id, ack_type) do
      {:ok, msg} ->
        viewer = conn.assigns.current_user
        read_at = if read_receipt_visible?(msg, viewer), do: msg.read_at, else: nil
        json(conn, %{message: %{id: msg.id, delivered_at: msg.delivered_at, read_at: read_at}})

      {:error, :not_found} ->
        conn |> put_status(:not_found) |> json(%{error: "message_not_found"})

      {:error, :forbidden} ->
        conn |> put_status(:forbidden) |> json(%{error: "forbidden"})
    end
  end

  def delete(conn, %{"message_id" => message_id}) do
    case Relay.delete_message(conn.assigns.current_user, message_id) do
      {:ok, _msg} ->
        json(conn, %{success: true})

      {:error, :not_found} ->
        conn |> put_status(:not_found) |> json(%{error: "message_not_found"})

      {:error, :forbidden} ->
        conn |> put_status(:forbidden) |> json(%{error: "forbidden"})
    end
  end

  defp message_json(m, viewer) do
    %{
      id: m.id,
      room_type: m.room_type,
      room_id: m.room_id,
      circle_id: m.room_id,
      sender_id: m.sender_id,
      kind: m.kind,
      body: m.body,
      metadata: m.metadata,
      delivered_at: m.delivered_at,
      read_at: if(read_receipt_visible?(m, viewer), do: m.read_at, else: nil),
      expires_at: m.expires_at,
      inserted_at: m.inserted_at
    }
  end

  defp read_receipt_visible?(message, %User{read_receipts_enabled: true} = viewer) do
    sender = Repo.get(User, message.sender_id)

    sender_enabled? = match?(%User{read_receipts_enabled: true}, sender)

    sender_enabled? and
      (message.room_type != "direct" or direct_both_receipts_enabled?(message.room_id, viewer.id))
  end

  defp read_receipt_visible?(_, _), do: false

  defp direct_both_receipts_enabled?(direct_id, viewer_id) do
    case Repo.get(DirectChat, direct_id) do
      %DirectChat{} = direct ->
        peer_id = if direct.user_a_id == viewer_id, do: direct.user_b_id, else: direct.user_a_id
        match?(%User{read_receipts_enabled: true}, Repo.get(User, peer_id))

      _ ->
        false
    end
  end
end
