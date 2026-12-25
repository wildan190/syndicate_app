defmodule SyndicCore.Application do
  @moduledoc false

  use Application

  @impl true
  def start(_type, _args) do
    children = [
      SyndicCoreWeb.Telemetry,
      SyndicCore.Repo,
      {Phoenix.PubSub, name: SyndicCore.PubSub},
      {Oban, Application.fetch_env!(:syndic_core, Oban)},
      # EDA Consumers
      SyndicCore.Consumers.CircleFanoutConsumer,
      SyndicCore.Consumers.PingPriorityConsumer,
      SyndicCore.Consumers.FeedProjectionConsumer,
      SyndicCore.Consumers.MessageRetentionConsumer,
      SyndicCore.Consumers.AuditConsumer,
      # Socket presence (online/offline & last seen realtime)
      SyndicCore.PresenceTracker,
      # Transactional Outbox Relay
      SyndicCore.Events.Outbox,
      # Phoenix Endpoint
      SyndicCoreWeb.Endpoint
    ]

    opts = [strategy: :one_for_one, name: SyndicCore.Supervisor]
    Supervisor.start_link(children, opts)
  end

  @impl true
  def config_change(changed, _new, removed) do
    SyndicCoreWeb.Endpoint.config_change(changed, removed)
    :ok
  end
end
