defmodule SyndicCore.Relay do
  @moduledoc """
  Ephemeral store-and-forward message relay, PING!!! priority dispatch, dan ACK.

  Pesan menempel pada *ruang* (`SyndicCore.Rooms`): `"circle"` = chat grup,
  `"direct"` = chat 2 orang. Relay tidak peduli jenis ruangnya — otorisasi dan
  topik realtime diturunkan lewat Rooms.

  Untuk latensi serendah mungkin (termasuk koneksi lintas negara), broadcast
  WebSocket (`new_message`, `ping_received`, `message_acked`, `message_deleted`)
  dikirim langsung segera setelah transaksi DB commit, tanpa menunggu polling Outbox.
  Event tetap dicatat di Transactional Outbox untuk consumer asinkron (FCM push,
  retensi, dan audit).
  """

  import Ecto.Query
  alias Ecto.Multi
  alias SyndicCore.Repo
  alias SyndicCore.Accounts.User
  alias SyndicCore.Events.{Outbox, Types}
  alias SyndicCore.Relay.Message
  alias SyndicCore.Rooms

  @default_ttl_seconds 86_400

  def send_message(%User{} = sender, room, attrs) when is_map(room) do
    kind = Map.get(attrs, "kind", "text")
    ttl = Map.get(attrs, "ttl_seconds", @default_ttl_seconds)
    expires_at = DateTime.add(DateTime.utc_now(), ttl, :second)

    msg_attrs = %{
      room_type: room.type,
      room_id: room.id,
      sender_id: sender.id,
      kind: kind,
      body: Map.get(attrs, "body"),
      metadata: Map.get(attrs, "metadata", %{}),
      expires_at: expires_at
    }

    event_type = if kind == "ping", do: Types.ping_dispatched(), else: Types.message_sent()

    result =
      Multi.new()
      |> Multi.insert(:message, Message.changeset(%Message{}, msg_attrs))
      |> Outbox.append(:relay_event, fn %{message: msg} ->
        %{
          event_type: event_type,
          aggregate_type: room.type,
          aggregate_id: room.id,
          actor_id: sender.id,
          payload: build_message_payload(msg, sender, room)
        }
      end)
      |> Repo.transaction()

    case result do
      {:ok, %{message: msg}} ->
        topic = Rooms.topic(room)
        payload = build_message_payload(msg, sender, room)

        if kind == "ping" do
          SyndicCoreWeb.Endpoint.broadcast!(topic, "ping_received", %{
            message_id: msg.id,
            room_type: room.type,
            room_id: room.id,
            circle_id: room.id,
            sender_id: sender.id,
            sender_pin: sender.pin,
            sender_name: sender.display_name,
            body: "PING!!!",
            inserted_at: msg.inserted_at
          })
        else
          SyndicCoreWeb.Endpoint.broadcast!(topic, "new_message", payload)
        end

        Outbox.notify_relay()
        {:ok, msg}

      {:error, :message, changeset, _} ->
        {:error, changeset}

      {:error, _step, reason, _} ->
        {:error, reason}
    end
  end

  def dispatch_ping(%User{} = sender, room) when is_map(room) do
    send_message(sender, room, %{"kind" => "ping", "body" => "PING!!!"})
  end

  def ack_message(%User{} = actor, message_id, ack_type \\ "delivered") do
    case Repo.get(Message, message_id) do
      nil ->
        {:error, :not_found}

      %Message{} = msg ->
        if not Rooms.member_of?(msg.room_type, msg.room_id, actor.id) do
          {:error, :forbidden}
        else
          # Fast-path: hindari transaksi DB dan broadcast duplikat jika status ACK sudah tercapai.
          already_acked? =
            case ack_type do
              "read" -> not is_nil(msg.read_at) and not is_nil(msg.delivered_at)
              _ -> not is_nil(msg.delivered_at)
            end

          if already_acked? do
            {:ok, msg}
          else
            persist_ack(actor, msg, ack_type)
          end
        end
    end
  end

  defp persist_ack(%User{} = actor, %Message{} = msg, ack_type) do
    now = DateTime.utc_now()

    receipt_enabled? =
      ack_type == "read" and
        actor.read_receipts_enabled and
        sender_read_receipts_enabled?(msg.sender_id)

    updates =
      case ack_type do
        "read" ->
          %{
            delivered_at: msg.delivered_at || now,
            read_at: if(receipt_enabled?, do: now, else: nil)
          }

        _ ->
          %{
            delivered_at: msg.delivered_at || now,
            read_at: msg.read_at
          }
      end

    result =
      Multi.new()
      |> Multi.update(:message, Message.changeset(msg, updates))
      |> Outbox.append(:message_acked, fn %{message: updated} ->
        %{
          event_type: Types.message_acked(),
          aggregate_type: updated.room_type,
          aggregate_id: updated.room_id,
          actor_id: actor.id,
          payload: build_ack_payload(updated, actor.id, ack_type)
        }
      end)
      |> Repo.transaction()

    case result do
      {:ok, %{message: updated}} ->
        topic = Rooms.topic(%{type: updated.room_type, id: updated.room_id})

        SyndicCoreWeb.Endpoint.broadcast!(
          topic,
          "message_acked",
          build_ack_payload(updated, actor.id, ack_type)
        )

        Outbox.notify_relay()
        {:ok, updated}

      {:error, _step, reason, _} ->
        {:error, reason}
    end
  end

  defp sender_read_receipts_enabled?(sender_id) do
    SyndicCore.FastCache.fetch({:read_receipts, sender_id}, 15_000, fn ->
      Repo.one(from u in User, where: u.id == ^sender_id, select: u.read_receipts_enabled) == true
    end)
  end

  def list_pending_messages(%User{}, room, opts \\ []) when is_map(room) do
    now = DateTime.utc_now()
    since = Keyword.get(opts, :since)
    limit = Keyword.get(opts, :limit, 100) |> min(200) |> max(1)

    query =
      from(m in Message,
        where:
          m.room_type == ^room.type and m.room_id == ^room.id and
            (is_nil(m.expires_at) or m.expires_at > ^now),
        order_by: [asc: m.inserted_at],
        limit: ^limit
      )

    query =
      case parse_since(since) do
        {:ok, since_dt} -> from(m in query, where: m.inserted_at > ^since_dt)
        _ -> query
      end

    {:ok, Repo.all(query)}
  end

  def delete_message(%User{} = actor, message_id) do
    case Repo.get(Message, message_id) do
      nil ->
        {:error, :not_found}

      %Message{} = msg ->
        with {:ok, room} <- Rooms.resolve(msg.room_type, msg.room_id, actor),
             true <- Rooms.can_moderate?(room, msg.sender_id, actor.id) do
          payload = %{
            message_id: msg.id,
            room_type: msg.room_type,
            room_id: msg.room_id,
            circle_id: msg.room_id
          }

          result =
            Multi.new()
            |> Multi.delete(:message, msg)
            |> Outbox.append(:message_deleted, fn %{message: deleted} ->
              %{
                event_type: Types.message_deleted(),
                aggregate_type: deleted.room_type,
                aggregate_id: deleted.room_id,
                actor_id: actor.id,
                payload: payload
              }
            end)
            |> Repo.transaction()

          case result do
            {:ok, %{message: deleted}} ->
              topic = Rooms.topic(%{type: deleted.room_type, id: deleted.room_id})
              SyndicCoreWeb.Endpoint.broadcast!(topic, "message_deleted", payload)
              Outbox.notify_relay()
              {:ok, deleted}

            {:error, _step, reason, _} ->
              {:error, reason}
          end
        else
          {:error, reason} -> {:error, reason}
          false -> {:error, :forbidden}
        end
    end
  end

  defp build_message_payload(msg, sender, room) do
    %{
      message_id: msg.id,
      room_type: room.type,
      room_id: room.id,
      circle_id: room.id,
      sender_id: sender.id,
      sender_pin: sender.pin,
      sender_name: sender.display_name,
      kind: msg.kind,
      body: msg.body,
      metadata: msg.metadata,
      expires_at: msg.expires_at,
      inserted_at: msg.inserted_at
    }
  end

  defp build_ack_payload(updated, actor_id, ack_type) do
    %{
      message_id: updated.id,
      room_type: updated.room_type,
      room_id: updated.room_id,
      circle_id: updated.room_id,
      acked_by: actor_id,
      ack_type: ack_type,
      delivered_at: updated.delivered_at,
      read_at: updated.read_at
    }
  end

  defp parse_since(%DateTime{} = dt), do: {:ok, dt}

  defp parse_since(str) when is_binary(str) and str != "" do
    case DateTime.from_iso8601(str) do
      {:ok, dt, _offset} -> {:ok, dt}
      _ -> :error
    end
  end

  defp parse_since(_), do: :error
end
