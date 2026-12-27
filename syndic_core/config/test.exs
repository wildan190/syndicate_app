import Config

config :syndic_core, SyndicCore.Repo,
  username: System.get_env("PGUSER", "postgres"),
  password: System.get_env("PGPASSWORD", "postgres"),
  hostname: System.get_env("PGHOST", "localhost"),
  port: String.to_integer(System.get_env("PGPORT", "5432")),
  database:
    System.get_env("PGDATABASE", "syndic_core_test#{System.get_env("MIX_TEST_PARTITION")}"),
  pool: Ecto.Adapters.SQL.Sandbox,
  pool_size: System.schedulers_online() * 2

config :syndic_core, SyndicCoreWeb.Endpoint,
  http: [ip: {127, 0, 0, 1}, port: 4002],
  secret_key_base:
    "test_only_secret_key_base_syndic_core_messenger_phase_1_64_bytes_minimum_length",
  server: false

config :syndic_core, Oban, testing: :inline
config :logger, level: :warning
config :phoenix, :plug_init_mode, :runtime
