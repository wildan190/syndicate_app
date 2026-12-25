defmodule SyndicCore.Events.Bus do
  @moduledoc """
  Internal BEAM Event Bus built on Phoenix.PubSub with typed topic dispatch.
  """

  alias SyndicCore.Events.Envelope

  @pubsub SyndicCore.PubSub
  @all_events_topic "events:all"

  @spec topic_for(String.t()) :: String.t()
  def topic_for(event_type) when is_binary(event_type), do: "events:#{event_type}"

  @spec subscribe(String.t() | :all) :: :ok | {:error, term()}
  def subscribe(:all), do: Phoenix.PubSub.subscribe(@pubsub, @all_events_topic)

  def subscribe(event_type) when is_binary(event_type) do
    Phoenix.PubSub.subscribe(@pubsub, topic_for(event_type))
  end

  @spec publish(Envelope.t()) :: :ok | {:error, term()}
  def publish(%Envelope{} = envelope) do
    message = {:domain_event, envelope}

    with :ok <- Phoenix.PubSub.broadcast(@pubsub, topic_for(envelope.event_type), message) do
      Phoenix.PubSub.broadcast(@pubsub, @all_events_topic, message)
    end
  end
end
