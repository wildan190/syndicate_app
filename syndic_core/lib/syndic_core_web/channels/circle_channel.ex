defmodule SyndicCoreWeb.CircleChannel do
  use SyndicCoreWeb, :channel

  alias SyndicCore.{Circles, Directs, Relay}

  @impl true
  def join("circle:" <> circle_id, _payload, socket) do
    user = socket.assigns.current_user

    if Circles.member?(circle_id, user.id) do
      {:ok, assign(socket, :room_type, "circle") |> assign(:room_id, circle_id)}
    else
      {:error, %{reason: "forbidden"}}
    end
  end

  # Topik chat 2 orang: peserta direct chat saja yang boleh join.
  def join("direct:" <> direct_id, _payload, socket) do
    user = socket.assigns.current_user

    if Directs.allowed_participant?(direct_id, user.id) do
      {:ok, assign(socket, :room_type, "direct") |> assign(:room_id, direct_id)}
    else
      {:error, %{reason: "forbidden"}}
    end
  end

  def join("presence:lobby", _payload, socket) do
    {:ok, socket}
  end

  # Topik pribadi: hanya pemiliknya yang boleh bergabung. Dipakai untuk menerima
  # update presence pengguna lain secara realtime yang sudah disaring privacy.
  def join("user:" <> user_id, _payload, socket) do
    if socket.assigns.current_user.id == user_id do
      {:ok, socket}
    else
      {:error, %{reason: "forbidden"}}
    end
  end

  @impl true
  def handle_in("send_message", payload, socket) do
    user = socket.assigns.current_user
    room = %{type: socket.assigns.room_type, id: socket.assigns.room_id}

    case Relay.send_message(user, room, payload) do
      {:ok, msg} -> {:reply, {:ok, %{message_id: msg.id}}, socket}
      {:error, reason} -> {:reply, {:error, %{reason: inspect(reason)}}, socket}
    end
  end

  def handle_in("dispatch_ping", _payload, socket) do
    user = socket.assigns.current_user
    room = %{type: socket.assigns.room_type, id: socket.assigns.room_id}

    case Relay.dispatch_ping(user, room) do
      {:ok, msg} -> {:reply, {:ok, %{message_id: msg.id}}, socket}
      {:error, reason} -> {:reply, {:error, %{reason: inspect(reason)}}, socket}
    end
  end

  def handle_in("ack_message", %{"message_id" => message_id} = payload, socket) do
    user = socket.assigns.current_user
    ack_type = Map.get(payload, "ack_type", "delivered")

    case Relay.ack_message(user, message_id, ack_type) do
      {:ok, msg} -> {:reply, {:ok, %{message_id: msg.id}}, socket}
      {:error, reason} -> {:reply, {:error, %{reason: inspect(reason)}}, socket}
    end
  end

  def handle_in("ack_messages", %{"message_ids" => message_ids} = payload, socket)
      when is_list(message_ids) do
    user = socket.assigns.current_user
    ack_type = Map.get(payload, "ack_type", "delivered")

    acked_ids =
      message_ids
      |> Enum.take(100)
      |> Enum.reduce([], fn id, acc ->
        case Relay.ack_message(user, id, ack_type) do
          {:ok, msg} -> [msg.id | acc]
          _ -> acc
        end
      end)
      |> Enum.reverse()

    {:reply, {:ok, %{message_ids: acked_ids}}, socket}
  end

  def handle_in("sync_messages", payload, socket) do
    room = %{type: socket.assigns.room_type, id: socket.assigns.room_id}
    since = Map.get(payload, "since")
    limit = Map.get(payload, "limit", 100)

    {:ok, messages} =
      Relay.list_pending_messages(socket.assigns.current_user, room, since: since, limit: limit)

    serialized =
      Enum.map(messages, fn m ->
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
          read_at: m.read_at,
          expires_at: m.expires_at,
          inserted_at: m.inserted_at
        }
      end)

    {:reply, {:ok, %{messages: serialized}}, socket}
  end

  def handle_in("user_typing", payload, socket) do
    user = socket.assigns.current_user
    is_typing = Map.get(payload, "typing", true)

    broadcast_from!(socket, "user_typing", %{
      user_id: user.id,
      display_name: user.display_name,
      typing: is_typing
    })

    {:noreply, socket}
  end
end
