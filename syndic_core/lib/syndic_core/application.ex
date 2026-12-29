defmodule SyndicCore.Application do
  @moduledoc false

  use Application

  @impl true
  def start(_type, _args) do
    children =
      [
        SyndicCoreWeb.Telemetry,
        SyndicCore.Repo,
        {Phoenix.PubSub, name: SyndicCore.PubSub},
        {Task.Supervisor, name: SyndicCore.TaskSupervisor},
        SyndicCore.FastCache,
        {Oban, Application.fetch_env!(:syndic_core, Oban)},
        # EDA Consumers
        SyndicCore.Consumers.CircleFanoutConsumer,
        SyndicCore.Consumers.PingPriorityConsumer,
        SyndicCore.Consumers.MessagePushConsumer,
        SyndicCore.Consumers.FeedProjectionConsumer,
        SyndicCore.Consumers.MessageRetentionConsumer,
        SyndicCore.Consumers.AuditConsumer,
        # Socket presence (online/offline & last seen realtime)
        SyndicCore.PresenceTracker,
        # Transactional Outbox Relay
        SyndicCore.Events.Outbox,
        # Phoenix Endpoint
        SyndicCoreWeb.Endpoint
      ] ++ fcm_children()

    opts = [strategy: :one_for_one, name: SyndicCore.Supervisor]
    Supervisor.start_link(children, opts)
  end

  defp fcm_children do
    config = Application.get_env(:syndic_core, :fcm, [])

    credentials =
      if is_list(config),
        do: Keyword.get(config, :credentials),
        else: Map.get(config, :credentials)

    project_id =
      if is_list(config), do: Keyword.get(config, :project_id), else: Map.get(config, :project_id)

    if is_map(credentials) and is_binary(project_id) do
      [
        {Goth, name: SyndicCore.Goth, source: {:service_account, credentials, []}},
        {SyndicCore.FCM, adapter: Pigeon.FCM, auth: SyndicCore.Goth, project_id: project_id}
      ]
    else
      []
    end
  end

  @impl true
  def config_change(changed, _new, removed) do
    SyndicCoreWeb.Endpoint.config_change(changed, removed)
    :ok
  end
end
