defmodule SyndicCore.Relay do
  @moduledoc """
  Ephemeral store-and-forward message relay, PING!!! priority dispatch, dan ACK.

  Pesan menempel pada *ruang* (`SyndicCore.Rooms`): `"circle"` = chat grup,
  `"direct"` = chat 2 orang. Relay tidak peduli jenis ruangnya — otorisasi dan
  topik realtime diturunkan lewat Rooms.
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
          payload: %{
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
        }
      end)
      |> Repo.transaction()

    case result do
      {:ok, %{message: msg}} ->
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
          now = DateTime.utc_now()
          sender = Repo.get(User, msg.sender_id)

          receipt_enabled? =
            (actor.read_receipts_enabled and sender) && sender.read_receipts_enabled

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
                  read_at: if(receipt_enabled?, do: msg.read_at, else: nil)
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
                payload: %{
                  message_id: updated.id,
                  room_type: updated.room_type,
                  room_id: updated.room_id,
                  circle_id: updated.room_id,
                  acked_by: actor.id,
                  ack_type: ack_type,
                  delivered_at: updated.delivered_at,
                  read_at: updated.read_at
                }
              }
            end)
            |> Repo.transaction()

          case result do
            {:ok, %{message: updated}} ->
              Outbox.notify_relay()
              {:ok, updated}

            {:error, _step, reason, _} ->
              {:error, reason}
          end
        end
    end
  end

  def list_pending_messages(%User{}, room) when is_map(room) do
    now = DateTime.utc_now()

    messages =
      from(m in Message,
        where:
          m.room_type == ^room.type and m.room_id == ^room.id and
            (is_nil(m.expires_at) or m.expires_at > ^now),
        order_by: [asc: m.inserted_at],
        limit: 100
      )
      |> Repo.all()

    {:ok, messages}
  end

  def delete_message(%User{} = actor, message_id) do
    case Repo.get(Message, message_id) do
      nil ->
        {:error, :not_found}

      %Message{} = msg ->
        with {:ok, room} <- Rooms.resolve(msg.room_type, msg.room_id, actor),
             true <- Rooms.can_moderate?(room, msg.sender_id, actor.id) do
          result =
            Multi.new()
            |> Multi.delete(:message, msg)
            |> Outbox.append(:message_deleted, fn %{message: deleted} ->
              %{
                event_type: Types.message_deleted(),
                aggregate_type: deleted.room_type,
                aggregate_id: deleted.room_id,
                actor_id: actor.id,
                payload: %{
                  message_id: deleted.id,
                  room_type: deleted.room_type,
                  room_id: deleted.room_id,
                  circle_id: deleted.room_id
                }
              }
            end)
            |> Repo.transaction()

          case result do
            {:ok, %{message: deleted}} ->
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
end
