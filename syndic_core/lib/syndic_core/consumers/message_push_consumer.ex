defmodule SyndicCore.Consumers.MessagePushConsumer do
  @moduledoc "Sends generic, content-safe FCM notifications to offline room members."

  use GenServer
  @behaviour SyndicCore.Events.Consumer
  require Logger

  import Ecto.Query
  alias SyndicCore.Repo
  alias SyndicCore.Accounts.{User, UserToken}
  alias SyndicCore.Circles.CircleMember
  alias SyndicCore.Directs.DirectChat
  alias SyndicCore.Events.{Bus, Consumer, Envelope, Types}
  alias SyndicCore.Relay

  @consumer_name "message_push_consumer"

  def start_link(opts \\ []), do: GenServer.start_link(__MODULE__, opts, name: __MODULE__)

  @impl true
  def init(_opts) do
    Bus.subscribe(Types.message_sent())
    Bus.subscribe(Types.ping_dispatched())
    Bus.subscribe(Types.contact_requested())
    {:ok, %{}}
  end

  @impl true
  def handle_info({:domain_event, %Envelope{} = envelope}, state) do
    Task.Supervisor.start_child(SyndicCore.TaskSupervisor, fn ->
      Consumer.process_idempotently(@consumer_name, envelope, &handle_event/1)
    end)

    {:noreply, state}
  end

  @impl SyndicCore.Events.Consumer
  def handle_event(%Envelope{event_type: "pin.contact_requested", payload: payload}) do
    recipient_id = field(payload, "recipient_id", :recipient_id)
    requester_id = field(payload, "requester_id", :requester_id)

    cond do
      not is_binary(recipient_id) or not is_binary(requester_id) ->
        :ok

      not fcm_enabled?() ->
        Logger.warning("FCM invitation delivery skipped: dispatcher not configured")

      true ->
        requester = Repo.get(User, requester_id)
        tokens = tokens_for_users([recipient_id])

        if tokens == [] do
          Logger.warning("FCM invitation delivery skipped: no active recipient device token")
        else
          sender_name = if requester, do: requester.display_name, else: "Seseorang"
          avatar_url = if requester, do: requester.avatar_url || "", else: ""
          contact_id = field(payload, "contact_id", :contact_id) || ""

          Enum.each(tokens, fn {token, _user_id} ->
            send_invitation_push(token, sender_name, avatar_url, contact_id)
          end)
        end
    end

    :ok
  end

  def handle_event(%Envelope{payload: payload}) do
    room_type = field(payload, "room_type", :room_type) || "circle"
    room_id = field(payload, "room_id", :room_id) || field(payload, "circle_id", :circle_id)
    sender_id = field(payload, "sender_id", :sender_id)

    cond do
      not is_binary(room_id) ->
        :ok

      not fcm_enabled?() ->
        Logger.warning("FCM delivery skipped: dispatcher not configured")

      true ->
        recipients =
          recipient_ids(room_type, room_id)
          |> Enum.reject(&(&1 == sender_id))
          |> Enum.uniq()

        tokens = tokens_for_users(recipients)

        if tokens == [] do
          Logger.warning(
            "FCM delivery skipped: no active recipient device token room_type=#{room_type}"
          )
        else
          Logger.debug(
            "FCM fanout started room_type=#{room_type} recipients=#{length(recipients)} devices=#{length(tokens)}"
          )

          avatar_url = sender_avatar_url(payload)

          tokens
          |> Enum.group_by(&elem(&1, 1), &elem(&1, 0))
          |> Enum.each(fn {user_id, user_tokens} ->
            delivered? =
              Enum.map(user_tokens, &send_push(&1, payload, room_type, room_id, avatar_url))
              |> Enum.any?(&(&1 == :ok))

            if delivered?, do: mark_delivered(user_id, payload)
          end)
        end
    end

    :ok
  end

  defp send_invitation_push(token, sender_name, avatar_url, contact_id) do
    data = %{
      "kind" => "contact_invitation",
      "title" => "Undangan kontak",
      "body" => "#{sender_name} ingin menambahkanmu ke kontak",
      "sender_name" => sender_name,
      "sender_avatar_url" => avatar_url,
      "contact_id" => contact_id
    }

    notification =
      Pigeon.FCM.Notification.new({:token, token}, nil, data)
      |> Map.put(:android, %{"priority" => "high"})

    case SyndicCore.FCM.push(notification) do
      %Pigeon.FCM.Notification{response: :success} ->
        :ok

      %Pigeon.FCM.Notification{response: :unregistered} ->
        clear_invalid_token(token)
        :error

      response ->
        Logger.warning("FCM invitation push failed: #{inspect(response)}")
        :error
    end
  rescue
    error ->
      Logger.warning("FCM invitation push failed: #{Exception.message(error)}")
      :error
  end

  defp recipient_ids("direct", room_id) do
    case Repo.get(DirectChat, room_id) do
      %DirectChat{user_a_id: a, user_b_id: b} -> [a, b]
      _ -> []
    end
  end

  defp recipient_ids("circle", room_id) do
    Repo.all(
      from member in CircleMember, where: member.circle_id == ^room_id, select: member.user_id
    )
  end

  defp recipient_ids(_, _), do: []

  defp tokens_for_users([]), do: []

  defp tokens_for_users(user_ids) do
    Repo.all(
      from token in UserToken,
        where:
          token.user_id in ^user_ids and is_nil(token.revoked_at) and not is_nil(token.fcm_token),
        select: {token.fcm_token, token.user_id}
    )
  end

  defp send_push(token, payload, room_type, room_id, sender_avatar_url) do
    sender_name = field(payload, "sender_name", :sender_name) || "Seseorang"
    message_kind = field(payload, "kind", :kind) || "text"
    message_body = field(payload, "body", :body) || ""
    metadata = field(payload, "metadata", :metadata) || %{}
    mime_type = if is_map(metadata), do: Map.get(metadata, "mime_type", ""), else: ""

    is_ping =
      field(payload, "kind", :kind) == "ping" or field(payload, "body", :body) == "PING!!!"

    title = if is_ping, do: "PING!!!", else: "Pesan baru"

    preview =
      cond do
        is_ping -> "PING!!!"
        message_kind == "voice" -> "🎙 Pesan suara"
        message_kind == "media" and String.starts_with?(mime_type, "image/") -> "📷 Foto"
        message_kind == "media" -> "📎 Lampiran"
        is_binary(message_body) and byte_size(message_body) <= 2_500 -> message_body
        true -> ""
      end

    # Text bodies are encrypted client-side. Keep a harmless fallback in the
    # visible FCM body; the Android client decrypts message_body locally.
    body =
      if message_kind == "text" and not is_ping,
        do: "Pesan baru",
        else: if(preview == "", do: "Pesan baru", else: preview)

    data = %{
      "message_id" => field(payload, "message_id", :message_id) || "",
      "title" => title,
      "body" => body,
      "sender_name" => sender_name,
      "room_type" => room_type,
      "room_id" => room_id,
      "kind" => if(is_ping, do: "ping", else: "message"),
      "message_kind" => message_kind,
      "message_body" =>
        if(message_kind == "text" and not is_ping and byte_size(message_body) <= 2_500,
          do: message_body,
          else: ""
        ),
      "message_mime_type" => mime_type,
      "sender_avatar_url" => sender_avatar_url
    }

    notification =
      Pigeon.FCM.Notification.new({:token, token}, nil, data)
      |> Map.put(:android, %{"priority" => "high"})

    case SyndicCore.FCM.push(notification) do
      %Pigeon.FCM.Notification{response: :success} ->
        :ok

      %Pigeon.FCM.Notification{response: :unregistered} ->
        clear_invalid_token(token)
        :error

      response ->
        Logger.warning("FCM push failed: #{inspect(response)}")
        :error
    end
  rescue
    error ->
      Logger.warning("FCM push failed: #{Exception.message(error)}")
      :error
  end

  defp sender_avatar_url(payload) do
    case field(payload, "sender_id", :sender_id) do
      sender_id when is_binary(sender_id) ->
        case Repo.get(User, sender_id) do
          %User{avatar_url: avatar_url} when is_binary(avatar_url) -> avatar_url
          _ -> ""
        end

      _ ->
        ""
    end
  end

  defp mark_delivered(user_id, payload) do
    message_id = field(payload, "message_id", :message_id)

    with message_id when is_binary(message_id) <- message_id,
         %User{} = recipient <- Repo.get(User, user_id),
         {:ok, _message} <- Relay.ack_message(recipient, message_id, "delivered") do
      :ok
    else
      _ -> Logger.debug("FCM accepted message but delivered receipt could not be stored")
    end
  end

  defp clear_invalid_token(token) do
    from(user_token in UserToken, where: user_token.fcm_token == ^token)
    |> Repo.update_all(set: [fcm_token: nil])
  end

  defp fcm_enabled?, do: not is_nil(Process.whereis(SyndicCore.FCM))
  defp field(map, string_key, atom_key), do: Map.get(map, string_key) || Map.get(map, atom_key)
end
