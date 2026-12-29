defmodule SyndicCoreWeb.RelayController do
  use SyndicCoreWeb, :controller

  import Ecto.Query
  alias SyndicCore.{Relay, Rooms}
  alias SyndicCore.Accounts.User
  alias SyndicCore.Directs.DirectChat
  alias SyndicCore.Repo
  alias SyndicCoreWeb.ErrorJSON

  # Pesan direct & circle berbagi alur yang sama; hanya prefiks path yang beda:
  # /api/circles/:id/... (grup) vs /api/directs/:id/... (chat 2 orang).

  def index(conn, %{"circle_id" => circle_id} = params) do
    render_messages(
      conn,
      Rooms.resolve("circle", circle_id, conn.assigns.current_user),
      params
    )
  end

  def index(conn, %{"direct_id" => direct_id} = params) do
    render_messages(
      conn,
      Rooms.resolve("direct", direct_id, conn.assigns.current_user),
      params
    )
  end

  defp render_messages(conn, resolved, params) do
    case resolved do
      {:ok, room} ->
        opts = [
          since: Map.get(params, "since"),
          limit: parse_limit(Map.get(params, "limit"))
        ]

        {:ok, messages} = Relay.list_pending_messages(conn.assigns.current_user, room, opts)
        viewer = conn.assigns.current_user
        receipt_map = preload_read_receipt_flags(messages, room, viewer)
        json(conn, %{messages: Enum.map(messages, &message_json(&1, viewer, receipt_map))})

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
    receipt_map = preload_read_receipt_flags([m], %{type: m.room_type, id: m.room_id}, viewer)
    message_json(m, viewer, receipt_map)
  end

  defp message_json(m, _viewer, receipt_map) do
    show_read_at? =
      Map.get(receipt_map, :viewer_enabled, false) and
        Map.get(receipt_map, :peer_enabled, true) and
        Map.get(receipt_map.senders, m.sender_id, false)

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
      read_at: if(show_read_at?, do: m.read_at, else: nil),
      expires_at: m.expires_at,
      inserted_at: m.inserted_at
    }
  end

  defp preload_read_receipt_flags([], _room, _viewer) do
    %{viewer_enabled: false, peer_enabled: false, senders: %{}}
  end

  defp preload_read_receipt_flags(_messages, _room, %User{read_receipts_enabled: false}) do
    %{viewer_enabled: false, peer_enabled: false, senders: %{}}
  end

  defp preload_read_receipt_flags(messages, room, %User{read_receipts_enabled: true} = viewer) do
    sender_ids = messages |> Enum.map(& &1.sender_id) |> Enum.uniq()

    senders =
      from(u in User,
        where: u.id in ^sender_ids,
        select: {u.id, u.read_receipts_enabled}
      )
      |> Repo.all()
      |> Map.new()

    peer_enabled =
      if room.type == "direct" do
        direct_both_receipts_enabled?(room.id, viewer.id)
      else
        true
      end

    %{viewer_enabled: true, peer_enabled: peer_enabled, senders: senders}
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

        Repo.one(from u in User, where: u.id == ^peer_id, select: u.read_receipts_enabled) ==
          true

      _ ->
        false
    end
  end

  defp parse_limit(nil), do: 100

  defp parse_limit(val) when is_binary(val) do
    case Integer.parse(val) do
      {n, _} when n > 0 -> min(n, 200)
      _ -> 100
    end
  end

  defp parse_limit(val) when is_integer(val) and val > 0, do: min(val, 200)
  defp parse_limit(_), do: 100
end
