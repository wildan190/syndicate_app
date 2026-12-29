import Config

config :syndic_core, SyndicCore.Repo,
  username: System.get_env("PGUSER", "postgres"),
  password: System.get_env("PGPASSWORD", "postgres"),
  hostname: System.get_env("PGHOST", "localhost"),
  port: String.to_integer(System.get_env("PGPORT", "5432")),
  database: System.get_env("PGDATABASE", "syndic_core_dev"),
  stacktrace: true,
  show_sensitive_data_on_credential_error: true,
  pool_size: 15,
  queue_target: 50,
  queue_interval: 1000,
  prepare: :named

config :syndic_core, SyndicCoreWeb.Endpoint,
  http: [
    ip: {0, 0, 0, 0},
    port: String.to_integer(System.get_env("PORT", "4000")),
    thousand_island_options: [
      num_acceptors: 32,
      transport_options: [nodelay: true, keepalive: true]
    ],
    http_options: [compress: true, compress_threshold: 256],
    websocket_options: [compress: true]
  ],
  check_origin: false,
  code_reloader: true,
  debug_errors: true,
  secret_key_base:
    "dev_only_secret_key_base_syndic_core_messenger_phase_1_64_bytes_minimum_length"

config :logger, :console, format: "[$level] $message\n"
config :phoenix, :stacktrace_depth, 20
config :phoenix, :plug_init_mode, :runtime
