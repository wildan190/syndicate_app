defmodule SyndicCoreWeb.FeedController do
  use SyndicCoreWeb, :controller

  alias SyndicCore.Feed
  alias SyndicCoreWeb.ErrorJSON

  def index(conn, _params) do
    items = Feed.list_feed(conn.assigns.current_user)
    json(conn, %{feed: items})
  end

  def toggle_like(conn, %{"post_id" => post_id}) do
    case Feed.toggle_like(conn.assigns.current_user, post_id) do
      {:ok, result} ->
        json(conn, result)

      {:error, :not_found} ->
        conn |> put_status(:not_found) |> json(%{error: "post_not_found"})
    end
  end

  def create(conn, params) do
    case Feed.publish_post(conn.assigns.current_user, params) do
      {:ok, post} ->
        conn
        |> put_status(:created)
        |> json(%{
          post: %{
            id: post.id,
            author_id: post.author_id,
            content: post.content,
            media_url: post.media_url,
            media_type: post.media_type,
            location: post.location,
            mentions: post.mentions,
            visibility: post.visibility,
            inserted_at: post.inserted_at
          }
        })

      {:error, %Ecto.Changeset{} = changeset} ->
        conn
        |> put_status(:unprocessable_entity)
        |> json(%{errors: ErrorJSON.translate_errors(changeset)})
    end
  end
end
