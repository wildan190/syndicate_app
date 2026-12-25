defmodule SyndicCoreWeb.CircleController do
  use SyndicCoreWeb, :controller

  alias SyndicCore.Circles
  alias SyndicCore.Privacy
  alias SyndicCoreWeb.ErrorJSON

  def index(conn, _params) do
    viewer = conn.assigns.current_user
    circles = Circles.list_user_circles(viewer)

    json(conn, %{
      circles:
        Enum.map(circles, fn c ->
          %{
            id: c.id,
            name: c.name,
            kind: c.kind,
            owner_id: c.owner_id,
            max_members: c.max_members,
            member_count: length(c.members),
            members:
              Enum.map(c.members, fn m ->
                %{
                  user_id: m.user_id,
                  role: m.role,
                  user:
                    if m.user do
                      Privacy.public_user(m.user, viewer)
                    else
                      nil
                    end
                }
              end)
          }
        end)
    })
  end

  def create(conn, params) do
    case Circles.create_circle(conn.assigns.current_user, params) do
      {:ok, circle} ->
        conn
        |> put_status(:created)
        |> json(%{
          circle: %{
            id: circle.id,
            name: circle.name,
            kind: circle.kind,
            owner_id: circle.owner_id,
            max_members: circle.max_members
          }
        })

      {:error, %Ecto.Changeset{} = changeset} ->
        conn |> put_status(:unprocessable_entity) |> json(%{errors: ErrorJSON.translate_errors(changeset)})
    end
  end

  def direct(conn, %{"target_user_id" => target_user_id}) do
    case Circles.find_or_create_direct_circle(conn.assigns.current_user, target_user_id) do
      {:ok, circle} ->
        json(conn, %{
          circle: %{
            id: circle.id,
            name: circle.name,
            kind: circle.kind,
            owner_id: circle.owner_id,
            max_members: circle.max_members,
            member_count: length(circle.members)
          }
        })

      {:error, :cannot_chat_with_self} ->
        conn |> put_status(:unprocessable_entity) |> json(%{error: "cannot_chat_with_self"})

      {:error, :not_found} ->
        conn |> put_status(:not_found) |> json(%{error: "user_not_found"})
    end
  end

  def add_member(conn, %{"circle_id" => circle_id, "user_id" => target_user_id}) do
    case Circles.add_member(conn.assigns.current_user, circle_id, target_user_id) do
      {:ok, member} ->
        conn
        |> put_status(:created)
        |> json(%{
          member: %{
            id: member.id,
            circle_id: member.circle_id,
            user_id: member.user_id,
            role: member.role,
            joined_at: member.joined_at
          }
        })

      {:error, :not_found} ->
        conn |> put_status(:not_found) |> json(%{error: "circle_not_found"})

      {:error, :forbidden} ->
        conn |> put_status(:forbidden) |> json(%{error: "forbidden"})

      {:error, :circle_full} ->
        conn |> put_status(:unprocessable_entity) |> json(%{error: "circle_max_30_members_reached"})

      {:error, %Ecto.Changeset{} = changeset} ->
        conn |> put_status(:unprocessable_entity) |> json(%{errors: ErrorJSON.translate_errors(changeset)})
    end
  end

  def delete(conn, %{"circle_id" => circle_id}) do
    case Circles.delete_circle(conn.assigns.current_user, circle_id) do
      {:ok, _circle} ->
        json(conn, %{success: true})

      {:error, :not_found} ->
        conn |> put_status(:not_found) |> json(%{error: "circle_not_found"})

      {:error, :forbidden} ->
        conn |> put_status(:forbidden) |> json(%{error: "forbidden"})
    end
  end
end
