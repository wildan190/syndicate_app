defmodule SyndicCore.Circles do
  @moduledoc """
  Circles = chat GRUP dengan batas ketat 30 anggota.

  Chat 2 orang BUKAN circle: percakapan pribadi hidup di `SyndicCore.Directs`
  (tabel `direct_chats`), sehingga istilah "circle" di seluruh produk selalu
  berarti grup.
  """

  import Ecto.Query
  alias Ecto.Multi
  alias SyndicCore.Repo
  alias SyndicCore.Accounts.User
  alias SyndicCore.Circles.{Circle, CircleMember}
  alias SyndicCore.Events.{Outbox, Types}

  @max_circle_members 30

  def max_circle_members, do: @max_circle_members

  def create_circle(%User{} = owner, attrs) do
    kind = "group"

    circle_attrs =
      attrs
      |> Map.put("owner_id", owner.id)
      |> Map.put("kind", kind)
      |> Map.put("max_members", @max_circle_members)

    now = DateTime.utc_now()

    result =
      Multi.new()
      |> Multi.insert(:circle, Circle.changeset(%Circle{}, circle_attrs))
      |> Multi.insert(:owner_member, fn %{circle: circle} ->
        CircleMember.changeset(%CircleMember{}, %{
          circle_id: circle.id,
          user_id: owner.id,
          role: "owner",
          joined_at: now
        })
      end)
      |> Outbox.append(:circle_created, fn %{circle: circle} ->
        %{
          event_type: Types.circle_created(),
          aggregate_type: "circle",
          aggregate_id: circle.id,
          actor_id: owner.id,
          payload: %{
            circle_id: circle.id,
            name: circle.name,
            kind: circle.kind,
            owner_id: owner.id
          }
        }
      end)
      |> Repo.transaction()

    case result do
      {:ok, %{circle: circle}} ->
        Outbox.notify_relay()
        {:ok, circle}

      {:error, :circle, changeset, _} ->
        {:error, changeset}

      {:error, _step, reason, _} ->
        {:error, reason}
    end
  end

  def add_member(%User{} = actor, circle_id, target_user_id) do
    result =
      Repo.transaction(fn ->
        circle =
          from(c in Circle, where: c.id == ^circle_id, lock: "FOR UPDATE")
          |> Repo.one()

        cond do
          is_nil(circle) ->
            Repo.rollback(:not_found)

          not member?(circle.id, actor.id) ->
            Repo.rollback(:forbidden)

          true ->
            current_count =
              from(m in CircleMember, where: m.circle_id == ^circle.id, select: count(m.id))
              |> Repo.one()

            if current_count >= circle.max_members do
              Repo.rollback(:circle_full)
            else
              changeset =
                CircleMember.changeset(%CircleMember{}, %{
                  circle_id: circle.id,
                  user_id: target_user_id,
                  role: "member",
                  joined_at: DateTime.utc_now()
                })

              case Repo.insert(changeset) do
                {:ok, member} ->
                  {:ok, _} =
                    Multi.new()
                    |> Outbox.append(:circle_member_added, %{
                      event_type: Types.circle_member_added(),
                      aggregate_type: "circle",
                      aggregate_id: circle.id,
                      actor_id: actor.id,
                      payload: %{
                        circle_id: circle.id,
                        user_id: target_user_id,
                        added_by: actor.id
                      }
                    })
                    |> Repo.transaction()

                  member

                {:error, cs} ->
                  Repo.rollback(cs)
              end
            end
        end
      end)

    case result do
      {:ok, member} ->
        Outbox.notify_relay()
        {:ok, member}

      {:error, reason} ->
        {:error, reason}
    end
  end

  def list_user_circles(%User{id: user_id}) do
    from(c in Circle,
      join: m in CircleMember,
      on: m.circle_id == c.id,
      where: m.user_id == ^user_id,
      order_by: [desc: c.updated_at],
      preload: [members: :user]
    )
    |> Repo.all()
  end

  def member?(circle_id, user_id) do
    Repo.exists?(
      from m in CircleMember, where: m.circle_id == ^circle_id and m.user_id == ^user_id
    )
  end

  def get_circle(circle_id), do: Repo.get(Circle, circle_id)

  def delete_circle(%User{} = actor, circle_id) do
    case Repo.get(Circle, circle_id) do
      nil ->
        {:error, :not_found}

      %Circle{} = circle ->
        if circle.owner_id != actor.id and not member?(circle_id, actor.id) do
          {:error, :forbidden}
        else
          Repo.transaction(fn ->
            Repo.delete_all(from m in CircleMember, where: m.circle_id == ^circle.id)

            Repo.delete_all(
              from m in SyndicCore.Relay.Message,
                where: m.room_type == "circle" and m.room_id == ^circle.id
            )

            Repo.delete(circle)
          end)

          {:ok, circle}
        end
    end
  end
end
