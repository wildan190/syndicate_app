defmodule SyndicCoreWeb.MomentsController do
  use SyndicCoreWeb, :controller

  alias SyndicCore.Moments
  alias SyndicCoreWeb.ErrorJSON

  def index(conn, _params) do
    json(conn, %{moments: Moments.list(conn.assigns.current_user)})
  end

  def create(conn, params) do
    case Moments.publish(conn.assigns.current_user, params) do
      {:ok, story} ->
        conn
        |> put_status(:created)
        |> json(%{
          moment: %{
            id: story.id,
            author_id: story.author_id,
            content: story.content,
            media_url: story.media_url,
            media_type: story.media_type,
            location: story.location,
            mentions: story.mentions,
            published_at: story.inserted_at,
            expires_at: story.expires_at
          }
        })

      {:error, %Ecto.Changeset{} = changeset} ->
        conn
        |> put_status(:unprocessable_entity)
        |> json(%{errors: ErrorJSON.translate_errors(changeset)})
    end
  end

  def view(conn, %{"id" => moment_id}) do
    case Moments.mark_viewed(conn.assigns.current_user, moment_id) do
      {:ok, result} -> json(conn, result)
      {:error, :not_found} -> conn |> put_status(:not_found) |> json(%{error: "moment_not_found"})
      {:error, :forbidden} -> conn |> put_status(:forbidden) |> json(%{error: "forbidden"})
    end
  end

  def viewers(conn, %{"id" => moment_id}) do
    case Moments.list_viewers(conn.assigns.current_user, moment_id) do
      {:ok, result} -> json(conn, result)
      {:error, :not_found} -> conn |> put_status(:not_found) |> json(%{error: "story_not_found"})
      {:error, :forbidden} -> conn |> put_status(:forbidden) |> json(%{error: "forbidden"})
    end
  end

  def delete(conn, %{"id" => moment_id}) do
    case Moments.delete(conn.assigns.current_user, moment_id) do
      {:ok, _story} -> json(conn, %{success: true})
      {:error, :not_found} -> conn |> put_status(:not_found) |> json(%{error: "moment_not_found"})
      {:error, :forbidden} -> conn |> put_status(:forbidden) |> json(%{error: "forbidden"})
    end
  end
end
