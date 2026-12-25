defmodule SyndicCore.Relay do
  @moduledoc """
  Ephemeral store-and-forward message relay, PING!!! priority dispatch, and ACK handling.
  """

  import Ecto.Query
  alias Ecto.Multi
  alias SyndicCore.Repo
  alias SyndicCore.Accounts.User
  alias SyndicCore.Circles
  alias SyndicCore.Events.{Outbox, Types}
  alias SyndicCore.Relay.Message

  @default_ttl_seconds 86_400

  def send_message(%User{} = sender, circle_id, attrs) do
    if not Circles.member?(circle_id, sender.id) do
      {:error, :forbidden}
    else
      kind = Map.get(attrs, "kind", "text")
      ttl = Map.get(attrs, "ttl_seconds", @default_ttl_seconds)
      expires_at = DateTime.add(DateTime.utc_now(), ttl, :second)

      msg_attrs = %{
        circle_id: circle_id,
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
            aggregate_type: "circle",
            aggregate_id: circle_id,
            actor_id: sender.id,
            payload: %{
              message_id: msg.id,
              circle_id: circle_id,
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
  end

  def dispatch_ping(%User{} = sender, circle_id) do
    send_message(sender, circle_id, %{"kind" => "ping", "body" => "PING!!!"})
  end

  def ack_message(%User{} = actor, message_id, ack_type \\ "delivered") do
    case Repo.get(Message, message_id) do
      nil ->
        {:error, :not_found}

      %Message{} = msg ->
        if not Circles.member?(msg.circle_id, actor.id) do
          {:error, :forbidden}
        else
          now = DateTime.utc_now()

          updates =
            case ack_type do
              "read" -> %{delivered_at: msg.delivered_at || now, read_at: now}
              _ -> %{delivered_at: msg.delivered_at || now}
            end

          result =
            Multi.new()
            |> Multi.update(:message, Message.changeset(msg, updates))
            |> Outbox.append(:message_acked, fn %{message: updated} ->
              %{
                event_type: Types.message_acked(),
                aggregate_type: "circle",
                aggregate_id: updated.circle_id,
                actor_id: actor.id,
                payload: %{
                  message_id: updated.id,
                  circle_id: updated.circle_id,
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

  def list_pending_messages(%User{} = user, circle_id) do
    if not Circles.member?(circle_id, user.id) do
      {:error, :forbidden}
    else
      now = DateTime.utc_now()

      messages =
        from(m in Message,
          where: m.circle_id == ^circle_id and (is_nil(m.expires_at) or m.expires_at > ^now),
          order_by: [asc: m.inserted_at],
          limit: 100
        )
        |> Repo.all()

      {:ok, messages}
    end
  end

  def delete_message(%User{} = actor, message_id) do
    case Repo.get(Message, message_id) do
      nil ->
        {:error, :not_found}

      %Message{} = msg ->
        circle = Repo.get(SyndicCore.Circles.Circle, msg.circle_id)
        is_owner = circle && circle.owner_id == actor.id
        if msg.sender_id == actor.id or is_owner do
          result =
            Multi.new()
            |> Multi.delete(:message, msg)
            |> Outbox.append(:message_deleted, fn %{message: deleted} ->
              %{
                event_type: Types.message_deleted(),
                aggregate_type: "circle",
                aggregate_id: deleted.circle_id,
                actor_id: actor.id,
                payload: %{
                  message_id: deleted.id,
                  circle_id: deleted.circle_id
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
          {:error, :forbidden}
        end
    end
  end
end
