defmodule SyndicCoreWeb.PrivacyController do
  use SyndicCoreWeb, :controller

  alias SyndicCore.Privacy

  @doc """
  Mengganti daftar pengecualian untuk satu field privacy.
  Body: `{ "field": "bio", "excluded_user_ids": ["<uuid>", ...] }`
  """
  def update_exceptions(conn, %{"field" => field, "excluded_user_ids" => ids})
      when is_list(ids) do
    case Privacy.replace_exceptions(conn.assigns.current_user, field, ids) do
      {:ok, saved} ->
        json(conn, %{field: field, excluded_user_ids: saved})

      {:error, :invalid_field} ->
        conn |> put_status(:unprocessable_entity) |> json(%{error: "invalid_field"})
    end
  end

  def update_exceptions(conn, _params) do
    conn |> put_status(:unprocessable_entity) |> json(%{error: "invalid_payload"})
  end
end
