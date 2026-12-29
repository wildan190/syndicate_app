defmodule SyndicCore.Events.OutboxEvent do
  use Ecto.Schema
  import Ecto.Changeset

  @primary_key {:id, :binary_id, autogenerate: true}
  @foreign_key_type :binary_id

  schema "outbox_events" do
    field :event_id, :binary_id
    field :event_type, :string
    field :version, :integer, default: 1
    field :aggregate_type, :string
    field :aggregate_id, :string
    field :actor_id, :string
    field :correlation_id, :string
    field :payload, :map, default: %{}
    field :status, :string, default: "pending"
    field :attempts, :integer, default: 0
    field :published_at, :utc_datetime_usec
    field :error_message, :string

    timestamps(type: :utc_datetime_usec)
  end

  def changeset(outbox_event, attrs) do
    outbox_event
    |> cast(attrs, [
      :event_id,
      :event_type,
      :version,
      :aggregate_type,
      :aggregate_id,
      :actor_id,
      :correlation_id,
      :payload,
      :status,
      :attempts,
      :published_at,
      :error_message
    ])
    |> validate_required([:event_id, :event_type, :version, :aggregate_type, :aggregate_id])
    |> unique_constraint(:event_id)
  end
end

defmodule SyndicCore.Events.Outbox do
  @moduledoc """
  Transactional Outbox helper for appending events inside `Ecto.Multi`
  and a `FOR UPDATE SKIP LOCKED` poller relay that dispatches to `SyndicCore.Events.Bus`.
  """

  use GenServer
  require Logger
  import Ecto.Query

  alias SyndicCore.Repo
  alias SyndicCore.Events.{Bus, Envelope, OutboxEvent}

  @poll_interval_ms 250
  @batch_size 100

  # --- Transactional Ecto.Multi Helper ---

  @doc """
  Appends a domain event to `outbox_events` inside an `Ecto.Multi`.
  `attrs_or_fun` can be a keyword/map or a 1-arity function receiving the multi results so far.
  """
  def append(multi, step_name, attrs_or_fun) do
    Ecto.Multi.insert(multi, {:outbox, step_name}, fn changes ->
      attrs =
        case attrs_or_fun do
          fun when is_function(fun, 1) -> fun.(changes)
          static -> static
        end

      envelope = Envelope.build!(attrs)

      OutboxEvent.changeset(%OutboxEvent{}, %{
        event_id: envelope.event_id,
        event_type: envelope.event_type,
        version: envelope.version,
        aggregate_type: envelope.aggregate_type,
        aggregate_id: envelope.aggregate_id,
        actor_id: envelope.actor_id,
        correlation_id: envelope.correlation_id,
        payload: envelope.payload,
        status: "pending"
      })
    end)
  end

  @doc """
  Notifies the local relay poller immediately after commit so latency stays minimal.
  """
  def notify_relay do
    case Process.whereis(__MODULE__) do
      nil -> :ok
      pid -> send(pid, :poll_now)
    end
  end

  # --- Relay GenServer ---

  def start_link(opts \\ []) do
    GenServer.start_link(__MODULE__, opts, name: __MODULE__)
  end

  @impl true
  def init(_opts) do
    schedule_poll(@poll_interval_ms)
    {:ok, %{pending_notify: false}}
  end

  @impl true
  def handle_info(:poll_now, state) do
    drain_mailbox_poll_nows()
    flush_pending()
    {:noreply, %{state | pending_notify: false}}
  end

  @impl true
  def handle_info(:poll_tick, state) do
    drain_mailbox_poll_nows()
    flush_pending()
    schedule_poll(@poll_interval_ms)
    {:noreply, state}
  end

  defp drain_mailbox_poll_nows do
    receive do
      :poll_now -> drain_mailbox_poll_nows()
    after
      0 -> :ok
    end
  end

  defp schedule_poll(interval) do
    Process.send_after(self(), :poll_tick, interval)
  end

  def flush_pending do
    Repo.transaction(fn ->
      events =
        from(e in OutboxEvent,
          where: e.status == "pending",
          order_by: [asc: e.inserted_at],
          limit: @batch_size,
          lock: "FOR UPDATE SKIP LOCKED"
        )
        |> Repo.all()

      if events != [] do
        now = DateTime.utc_now()

        {published_ids, failed} =
          Enum.reduce(events, {[], []}, fn record, {pub_acc, fail_acc} ->
            case dispatch_event(record) do
              :ok -> {[record.id | pub_acc], fail_acc}
              {:error, reason} -> {pub_acc, [{record, reason} | fail_acc]}
            end
          end)

        if published_ids != [] do
          from(e in OutboxEvent, where: e.id in ^published_ids)
          |> Repo.update_all(
            set: [status: "published", published_at: now],
            inc: [attempts: 1]
          )
        end

        Enum.each(failed, fn {record, reason} ->
          Logger.warning("Failed to publish outbox event #{record.event_id}: #{inspect(reason)}")

          record
          |> OutboxEvent.changeset(%{
            attempts: record.attempts + 1,
            error_message: inspect(reason)
          })
          |> Repo.update!()
        end)
      end

      length(events)
    end)
  rescue
    error ->
      Logger.error("Outbox relay poll failed: #{inspect(error)}")
      {:error, error}
  end

  defp dispatch_event(%OutboxEvent{} = record) do
    envelope = %Envelope{
      event_id: record.event_id,
      event_type: record.event_type,
      version: record.version,
      aggregate_type: record.aggregate_type,
      aggregate_id: record.aggregate_id,
      actor_id: record.actor_id,
      correlation_id: record.correlation_id,
      payload: record.payload || %{},
      occurred_at: record.inserted_at
    }

    Bus.publish(envelope)
  end
end
