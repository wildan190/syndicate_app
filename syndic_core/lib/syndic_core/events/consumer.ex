defmodule SyndicCore.Events.ProcessedEvent do
  use Ecto.Schema
  import Ecto.Changeset

  @primary_key {:id, :binary_id, autogenerate: true}
  @foreign_key_type :binary_id

  schema "processed_events" do
    field :consumer_name, :string
    field :event_id, :binary_id
    field :processed_at, :utc_datetime_usec
  end

  def changeset(record, attrs) do
    record
    |> cast(attrs, [:consumer_name, :event_id, :processed_at])
    |> validate_required([:consumer_name, :event_id, :processed_at])
    |> unique_constraint([:consumer_name, :event_id])
  end
end

defmodule SyndicCore.Events.DeadLetterEvent do
  use Ecto.Schema
  import Ecto.Changeset

  @primary_key {:id, :binary_id, autogenerate: true}
  @foreign_key_type :binary_id

  schema "dead_letter_events" do
    field :consumer_name, :string
    field :event_id, :binary_id
    field :event_type, :string
    field :payload, :map, default: %{}
    field :error_reason, :string
    field :failed_at, :utc_datetime_usec

    timestamps(type: :utc_datetime_usec)
  end

  def changeset(record, attrs) do
    record
    |> cast(attrs, [:consumer_name, :event_id, :event_type, :payload, :error_reason, :failed_at])
    |> validate_required([:consumer_name, :event_id, :event_type, :error_reason, :failed_at])
  end
end

defmodule SyndicCore.Events.Consumer do
  @moduledoc """
  Behaviour and idempotency + DLQ helper for decoupled event consumers.
  """

  require Logger
  alias SyndicCore.Repo
  alias SyndicCore.Events.{DeadLetterEvent, Envelope, ProcessedEvent}

  @callback handle_event(Envelope.t()) :: :ok | {:error, term()}

  @doc """
  Executes `fun` idempotently for `(consumer_name, envelope.event_id)`.
  If already processed, returns `:ok`. On error, records to `dead_letter_events`.
  """
  def process_idempotently(consumer_name, %Envelope{} = envelope, fun)
      when is_binary(consumer_name) and is_function(fun, 1) do
    result =
      Repo.transaction(fn ->
        changeset =
          ProcessedEvent.changeset(%ProcessedEvent{}, %{
            consumer_name: consumer_name,
            event_id: envelope.event_id,
            processed_at: DateTime.utc_now()
          })

        case Repo.insert(changeset,
               on_conflict: :nothing,
               conflict_target: [:consumer_name, :event_id]
             ) do
          {:ok, %ProcessedEvent{id: nil}} ->
            :already_processed

          {:ok, _inserted} ->
            case fun.(envelope) do
              :ok -> :ok
              {:error, reason} -> Repo.rollback(reason)
            end

          {:error, reason} ->
            Repo.rollback(reason)
        end
      end)

    case result do
      {:ok, :already_processed} ->
        :ok

      {:ok, :ok} ->
        :ok

      {:error, reason} ->
        Logger.error(
          "Consumer #{consumer_name} failed on event #{envelope.event_id} (#{envelope.event_type}): #{inspect(reason)}"
        )

        record_dlq(consumer_name, envelope, reason)
        {:error, reason}
    end
  end

  defp record_dlq(consumer_name, %Envelope{} = envelope, reason) do
    %DeadLetterEvent{}
    |> DeadLetterEvent.changeset(%{
      consumer_name: consumer_name,
      event_id: envelope.event_id,
      event_type: envelope.event_type,
      payload: envelope.payload || %{},
      error_reason: inspect(reason),
      failed_at: DateTime.utc_now()
    })
    |> Repo.insert()
  end
end
