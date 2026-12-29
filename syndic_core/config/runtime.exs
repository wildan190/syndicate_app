import Config

if service_account_json = System.get_env("FCM_SERVICE_ACCOUNT_JSON") do
  project_id = System.get_env("FCM_PROJECT_ID") || "syndicate-messenger"

  config :syndic_core, :fcm,
    credentials: Jason.decode!(service_account_json),
    project_id: project_id
end

if System.get_env("PHX_SERVER") do
  config :syndic_core, SyndicCoreWeb.Endpoint, server: true
end

if config_env() == :prod do
  database_url =
    System.get_env("DATABASE_URL") ||
      raise """
      environment variable DATABASE_URL is missing.
      For example: ecto://USER:PASS@HOST/DATABASE
      """

  maybe_ipv6 = if System.get_env("ECTO_IPV6") in ~w(true 1), do: [:inet6], else: []

  config :syndic_core, SyndicCore.Repo,
    url: database_url,
    pool_size: String.to_integer(System.get_env("POOL_SIZE") || "20"),
    queue_target: 50,
    queue_interval: 1000,
    prepare: :named,
    socket_options: maybe_ipv6

  secret_key_base =
    System.get_env("SECRET_KEY_BASE") ||
      raise """
      environment variable SECRET_KEY_BASE is missing.
      You can generate one by calling: mix phx.gen.secret
      """

  host = System.get_env("PHX_HOST") || "localhost"
  port = String.to_integer(System.get_env("PORT") || "4000")

  config :syndic_core, :dns_cluster_query, System.get_env("DNS_CLUSTER_QUERY")

  config :syndic_core, SyndicCoreWeb.Endpoint,
    url: [host: host, port: 443, scheme: "https"],
    http: [
      ip: {0, 0, 0, 0, 0, 0, 0, 0},
      port: port,
      thousand_island_options: [
        num_acceptors: 64,
        transport_options: [nodelay: true, keepalive: true]
      ],
      http_options: [compress: true, compress_threshold: 256],
      websocket_options: [compress: true]
    ],
    secret_key_base: secret_key_base
end
