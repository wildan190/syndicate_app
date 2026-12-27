defmodule SyndicCore.Consumers.MessageRetentionWorker do
  @moduledoc """
  Oban worker that deletes ephemeral messages once delivered or expired.
  Untuk pesan `voice`, blob terenkripsi di object storage ikut dihapus agar file
  tidak menumpuk (memanfaatkan retensi yang sudah ada, tanpa aturan lifecycle eksternal).
  """

  use Oban.Worker, queue: :retention, max_attempts: 3

  require Logger
  alias SyndicCore.Media
  alias SyndicCore.Repo
  alias SyndicCore.Relay.Message

  @impl Oban.Worker
  def perform(%Oban.Job{args: %{"message_id" => message_id}}) do
    case Repo.get(Message, message_id) do
      nil ->
        :ok

      %Message{metadata: metadata} = message ->
        metadata
        |> voice_storage_key()
        |> cleanup_blob()

        Repo.delete(message)
        :ok
    end
  end

  defp voice_storage_key(metadata) when is_map(metadata) do
    metadata["storage_key"] || metadata[:storage_key]
  end

  defp voice_storage_key(_), do: nil

  defp cleanup_blob(nil), do: :ok

  defp cleanup_blob(storage_key) when is_binary(storage_key) do
    case Media.delete_voice_blob(storage_key) do
      :ok ->
        :ok

      {:error, reason} ->
        Logger.warning("Gagal hapus blob voice #{storage_key}: #{inspect(reason)}")
    end
  end
end

defmodule SyndicCore.Consumers.MessageRetentionConsumer do
  @moduledoc """
  Retention / Ephemeral Consumer: schedules Oban cleanup after delivered_at or expires_at.
  """

  use GenServer
  @behaviour SyndicCore.Events.Consumer

  alias SyndicCore.Consumers.MessageRetentionWorker
  alias SyndicCore.Events.{Bus, Consumer, Envelope, Types}

  @consumer_name "message_retention_consumer"
  @post_delivery_grace_seconds 300

  def start_link(opts \\ []) do
    GenServer.start_link(__MODULE__, opts, name: __MODULE__)
  end

  @impl true
  def init(_opts) do
    Bus.subscribe(Types.message_sent())
    Bus.subscribe(Types.message_acked())
    {:ok, %{}}
  end

  @impl true
  def handle_info({:domain_event, %Envelope{} = envelope}, state) do
    Consumer.process_idempotently(@consumer_name, envelope, &handle_event/1)
    {:noreply, state}
  end

  @impl SyndicCore.Events.Consumer
  def handle_event(%Envelope{event_type: event_type, payload: payload}) do
    message_id = payload[:message_id] || payload["message_id"]

    cond do
      event_type == Types.message_acked() ->
        schedule_at = DateTime.add(DateTime.utc_now(), @post_delivery_grace_seconds, :second)

        %{"message_id" => message_id}
        |> MessageRetentionWorker.new(scheduled_at: schedule_at)
        |> Oban.insert()

        :ok

      event_type == Types.message_sent() ->
        case payload[:expires_at] || payload["expires_at"] do
          %DateTime{} = expires_at ->
            %{"message_id" => message_id}
            |> MessageRetentionWorker.new(scheduled_at: expires_at)
            |> Oban.insert()

          _ ->
            :ok
        end

        :ok

      true ->
        :ok
    end
  end
end
