defmodule SyndicCoreWeb.Plugs.AuthPlug do
  @moduledoc """
  Authenticates Bearer token + optional X-Device-Id header.
  """

  import Plug.Conn
  import Phoenix.Controller, only: [json: 2]
  alias SyndicCore.Accounts

  def init(opts), do: opts

  def call(conn, _opts) do
    with ["Bearer " <> token] <- get_req_header(conn, "authorization"),
         device_id <- conn |> get_req_header("x-device-id") |> List.first(),
         {:ok, user, user_token} <- Accounts.verify_token(token, device_id) do
      # Catat aktivitas: perbarui "terakhir dilihat" pada tiap request terautentikasi
      # (throttled di Accounts.touch_last_seen/1).
      user = Accounts.touch_last_seen(user)

      conn
      |> assign(:current_user, user)
      |> assign(:current_token, user_token)
    else
      _ ->
        conn
        |> put_status(:unauthorized)
        |> json(%{error: "unauthorized"})
        |> halt()
    end
  end
end
