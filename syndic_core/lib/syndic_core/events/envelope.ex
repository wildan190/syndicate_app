defmodule SyndicCore.Events.Envelope do
  @moduledoc """
  Builder and validator for immutable domain event envelopes.
  """

  alias SyndicCore.Events.Types

  @enforce_keys [
    :event_id,
    :event_type,
    :version,
    :aggregate_type,
    :aggregate_id,
    :payload,
    :occurred_at
  ]
  defstruct [
    :event_id,
    :event_type,
    :version,
    :aggregate_type,
    :aggregate_id,
    :actor_id,
    :correlation_id,
    :payload,
    :occurred_at
  ]

  @type t :: %__MODULE__{
          event_id: Ecto.UUID.t(),
          event_type: String.t(),
          version: pos_integer(),
          aggregate_type: String.t(),
          aggregate_id: String.t(),
          actor_id: String.t() | nil,
          correlation_id: String.t() | nil,
          payload: map(),
          occurred_at: DateTime.t()
        }

  @spec build(keyword() | map()) :: {:ok, t()} | {:error, term()}
  def build(attrs) when is_list(attrs), do: attrs |> Map.new() |> build()

  def build(attrs) when is_map(attrs) do
    event_type = Map.get(attrs, :event_type) || Map.get(attrs, "event_type")
    aggregate_type = Map.get(attrs, :aggregate_type) || Map.get(attrs, "aggregate_type")
    aggregate_id = Map.get(attrs, :aggregate_id) || Map.get(attrs, "aggregate_id")
    payload = Map.get(attrs, :payload) || Map.get(attrs, "payload") || %{}

    with :ok <- validate_required(event_type, aggregate_type, aggregate_id),
         :ok <- validate_event_type(event_type) do
      {:ok,
       %__MODULE__{
         event_id: Map.get(attrs, :event_id) || Ecto.UUID.generate(),
         event_type: event_type,
         version: Map.get(attrs, :version) || Types.schema_version(),
         aggregate_type: to_string(aggregate_type),
         aggregate_id: to_string(aggregate_id),
         actor_id: stringify_opt(Map.get(attrs, :actor_id) || Map.get(attrs, "actor_id")),
         correlation_id:
           stringify_opt(Map.get(attrs, :correlation_id) || Map.get(attrs, "correlation_id")) ||
             Ecto.UUID.generate(),
         payload: payload,
         occurred_at: Map.get(attrs, :occurred_at) || DateTime.utc_now()
       }}
    end
  end

  @spec build!(keyword() | map()) :: t()
  def build!(attrs) do
    case build(attrs) do
      {:ok, envelope} -> envelope
      {:error, reason} -> raise ArgumentError, "Invalid event envelope: #{inspect(reason)}"
    end
  end

  defp validate_required(nil, _, _), do: {:error, :missing_event_type}
  defp validate_required(_, nil, _), do: {:error, :missing_aggregate_type}
  defp validate_required(_, _, nil), do: {:error, :missing_aggregate_id}
  defp validate_required(_, _, _), do: :ok

  defp validate_event_type(event_type) do
    if event_type in Types.all() do
      :ok
    else
      {:error, {:unknown_event_type, event_type}}
    end
  end

  defp stringify_opt(nil), do: nil
  defp stringify_opt(val), do: to_string(val)
end
