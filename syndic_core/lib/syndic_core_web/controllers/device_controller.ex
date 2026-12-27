defmodule SyndicCoreWeb.DeviceController do
  use SyndicCoreWeb, :controller

  alias SyndicCore.Accounts

  def register_fcm_token(conn, %{"token" => token})
      when is_binary(token) and byte_size(token) > 0 do
    case Accounts.update_fcm_token(conn.assigns.current_token, token) do
      {:ok, _user_token} ->
        json(conn, %{success: true})

      {:error, changeset} ->
        conn
        |> put_status(:unprocessable_entity)
        |> json(%{
          errors: Ecto.Changeset.traverse_errors(changeset, fn {message, _opts} -> message end)
        })
    end
  end

  def register_fcm_token(conn, _params) do
    conn |> put_status(:bad_request) |> json(%{error: "token_required"})
  end
end
