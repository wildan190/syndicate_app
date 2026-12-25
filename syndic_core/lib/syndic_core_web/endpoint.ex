defmodule SyndicCoreWeb.Endpoint do
  use Phoenix.Endpoint, otp_app: :syndic_core

  socket "/socket", SyndicCoreWeb.UserSocket,
    websocket: true,
    longpoll: false

  plug Plug.RequestId
  plug Plug.Telemetry, event_prefix: [:phoenix, :endpoint]

  plug Plug.Parsers,
    parsers: [:urlencoded, :multipart, :json],
    pass: ["*/*"],
    length: 52_428_800,
    json_decoder: Phoenix.json_library()

  plug Plug.MethodOverride
  plug Plug.Head
  plug SyndicCoreWeb.Router
end
