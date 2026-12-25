defmodule SyndicCore.Repo do
  use Ecto.Repo,
    otp_app: :syndic_core,
    adapter: Ecto.Adapters.Postgres
end
