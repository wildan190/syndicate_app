import Config

config :syndic_core,
  ecto_repos: [SyndicCore.Repo],
  generators: [timestamp_type: :utc_datetime_usec, binary_id: true]

config :syndic_core, SyndicCoreWeb.Endpoint,
  url: [host: "localhost"],
  adapter: Bandit.PhoenixAdapter,
  render_errors: [
    formats: [json: SyndicCoreWeb.ErrorJSON],
    layout: false
  ],
  pubsub_server: SyndicCore.PubSub,
  live_view: [signing_salt: "syndic_lv_salt"]

config :syndic_core, Oban,
  engine: Oban.Engines.Basic,
  queues: [default: 10, retention: 10, notifications: 10],
  repo: SyndicCore.Repo

config :logger, :console,
  format: "$time $metadata[$level] $message\n",
  metadata: [:request_id]

config :phoenix, :json_library, Jason

import_config "#{config_env()}.exs"
