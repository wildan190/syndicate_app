defmodule SyndicCore.Consumers.PingPriorityConsumer do
  @moduledoc """
  PING!!! Priority Consumer: fast-path WebSocket broadcast + Push Notification hook (FCM/APNs).
  """

  use GenServer
  require Logger
  @behaviour SyndicCore.Events.Consumer

  alias SyndicCore.Events.{Bus, Consumer, Envelope, Types}

  @consumer_name "ping_priority_consumer"

  def start_link(opts \\ []) do
    GenServer.start_link(__MODULE__, opts, name: __MODULE__)
  end

  @impl true
  def init(_opts) do
    Bus.subscribe(Types.ping_dispatched())
    {:ok, %{}}
  end

  @impl true
  def handle_info({:domain_event, %Envelope{} = envelope}, state) do
    Consumer.process_idempotently(@consumer_name, envelope, &handle_event/1)
    {:noreply, state}
  end

  @impl SyndicCore.Events.Consumer
  def handle_event(%Envelope{payload: payload}) do
    circle_id = field(payload, "circle_id", :circle_id)
    sender_pin = field(payload, "sender_pin", :sender_pin)

    SyndicCoreWeb.Endpoint.broadcast!("circle:#{circle_id}", "ping_received", %{
      message_id: field(payload, "message_id", :message_id),
      circle_id: circle_id,
      sender_id: field(payload, "sender_id", :sender_id),
      sender_pin: sender_pin,
      sender_name: field(payload, "sender_name", :sender_name),
      body: "PING!!!",
      inserted_at: field(payload, "inserted_at", :inserted_at)
    })

    Logger.info("[PING!!!] Priority push hook triggered for circle=#{circle_id} by pin=#{sender_pin}")
    :ok
  end

  defp field(map, str_key, atom_key), do: Map.get(map, str_key) || Map.get(map, atom_key)
end
