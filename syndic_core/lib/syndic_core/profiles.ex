defmodule SyndicCore.Profiles do
  @moduledoc """
  Profile & Presence management (display name, bio status, avatar, presence).
  """

  alias Ecto.Multi
  alias SyndicCore.Repo
  alias SyndicCore.Accounts.User
  alias SyndicCore.Events.{Outbox, Types}

  def update_profile(%User{} = user, attrs) do
    changeset = User.profile_changeset(user, attrs)
    presence_changed? = Map.has_key?(changeset.changes, :presence)

    multi =
      Multi.new()
      |> Multi.update(:user, changeset)
      |> Outbox.append(:profile_updated, fn %{user: updated} ->
        %{
          event_type: Types.profile_updated(),
          aggregate_type: "user",
          aggregate_id: updated.id,
          actor_id: updated.id,
          payload: %{
            user_id: updated.id,
            display_name: updated.display_name,
            bio_status: updated.bio_status,
            avatar_url: updated.avatar_url,
            presence: updated.presence,
            last_seen_at: updated.last_seen_at || updated.updated_at
          }
        }
      end)

    multi =
      if presence_changed? do
        Outbox.append(multi, :presence_changed, fn %{user: updated} ->
          %{
            event_type: Types.presence_changed(),
            aggregate_type: "user",
            aggregate_id: updated.id,
            actor_id: updated.id,
            payload: %{
              user_id: updated.id,
              pin: updated.pin,
              presence: updated.presence,
              last_seen_at: updated.last_seen_at || updated.updated_at
            }
          }
        end)
      else
        multi
      end

    case Repo.transaction(multi) do
      {:ok, %{user: updated}} ->
        Outbox.notify_relay()
        {:ok, updated}

      {:error, :user, changeset, _} ->
        {:error, changeset}

      {:error, _step, reason, _} ->
        {:error, reason}
    end
  end
end
