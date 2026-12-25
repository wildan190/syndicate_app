defmodule SyndicCore.Consumers.AuditConsumer do
  @moduledoc """
  Audit / Security Consumer: records sensitive events without blocking the hot path.
  """

  use GenServer
  @behaviour SyndicCore.Events.Consumer

  alias SyndicCore.Repo
  alias SyndicCore.Accounts.AuditLog
  alias SyndicCore.Events.{Bus, Consumer, Envelope, Types}

  @consumer_name "audit_consumer"

  def start_link(opts \\ []) do
    GenServer.start_link(__MODULE__, opts, name: __MODULE__)
  end

  @impl true
  def init(_opts) do
    Bus.subscribe(Types.auth_login_failed())
    Bus.subscribe(Types.pin_lookup())
    Bus.subscribe(Types.circle_member_added())
    {:ok, %{}}
  end

  @impl true
  def handle_info({:domain_event, %Envelope{} = envelope}, state) do
    Consumer.process_idempotently(@consumer_name, envelope, &handle_event/1)
    {:noreply, state}
  end

  @impl SyndicCore.Events.Consumer
  def handle_event(%Envelope{} = envelope) do
    %AuditLog{}
    |> AuditLog.changeset(%{
      event_id: envelope.event_id,
      event_type: envelope.event_type,
      actor_id: envelope.actor_id,
      metadata: envelope.payload || %{}
    })
    |> Repo.insert!()

    :ok
  end
end
