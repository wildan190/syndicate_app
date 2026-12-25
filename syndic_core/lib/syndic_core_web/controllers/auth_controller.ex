defmodule SyndicCoreWeb.AuthController do
  use SyndicCoreWeb, :controller

  alias SyndicCore.Accounts
  alias SyndicCoreWeb.ErrorJSON

  def register(conn, params) do
    case Accounts.register_user(params) do
      {:ok, user} ->
        conn
        |> put_status(:created)
        |> json(%{
          user: %{
            id: user.id,
            email: user.email,
            pin: user.pin,
            display_name: user.display_name,
            bio_status: user.bio_status,
            avatar_url: user.avatar_url,
            presence: user.presence,
            last_seen_at: user.last_seen_at || user.updated_at,
            read_receipts_enabled: user.read_receipts_enabled,
            last_seen_privacy: user.last_seen_privacy,
            presence_privacy: user.presence_privacy,
            bio_privacy: user.bio_privacy
          }
        })

      {:error, %Ecto.Changeset{} = changeset} ->
        conn
        |> put_status(:unprocessable_entity)
        |> json(%{errors: ErrorJSON.translate_errors(changeset)})
    end
  end

  def login(conn, %{"email" => email, "password" => password, "device_id" => device_id} = params) do
    device_name = Map.get(params, "device_name", "unknown")

    case Accounts.authenticate(email, password, device_id, device_name) do
      {:ok, user, user_token} ->
        json(conn, %{
          token: user_token.token,
          device_id: user_token.device_id,
          user: %{
            id: user.id,
            email: user.email,
            pin: user.pin,
            display_name: user.display_name,
            bio_status: user.bio_status,
            avatar_url: user.avatar_url,
            presence: user.presence,
            last_seen_at: user.last_seen_at || user.updated_at,
            read_receipts_enabled: user.read_receipts_enabled,
            last_seen_privacy: user.last_seen_privacy,
            presence_privacy: user.presence_privacy,
            bio_privacy: user.bio_privacy
          }
        })

      {:error, :invalid_credentials} ->
        conn
        |> put_status(:unauthorized)
        |> json(%{error: "invalid_credentials"})
    end
  end

  def login(conn, _params) do
    conn
    |> put_status(:bad_request)
    |> json(%{error: "email, password, and device_id are required"})
  end
end
