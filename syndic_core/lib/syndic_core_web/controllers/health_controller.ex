defmodule SyndicCoreWeb.HealthController do
  use SyndicCoreWeb, :controller

  alias SyndicCore.Repo

  def check(conn, _params) do
    case Ecto.Adapters.SQL.query(Repo, "SELECT 1", []) do
      {:ok, _} ->
        json(conn, %{status: "ok", service: "syndic_core", db: "connected"})

      {:error, _} ->
        conn |> put_status(:service_unavailable) |> json(%{status: "error", db: "disconnected"})
    end
  end
end
