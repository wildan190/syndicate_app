defmodule SyndicCoreWeb.ProfileController do
  use SyndicCoreWeb, :controller

  alias SyndicCore.Profiles
  alias SyndicCore.Privacy
  alias SyndicCoreWeb.ErrorJSON

  def show(conn, _params) do
    user = conn.assigns.current_user

    json(conn, %{
      profile:
        Map.merge(profile_json(user), %{
          email: user.email,
          privacy_exceptions: Privacy.exceptions_map(user)
        })
    })
  end

  def update(conn, params) do
    user = conn.assigns.current_user

    case Profiles.update_profile(user, params) do
      {:ok, updated} ->
        json(conn, %{
          profile:
            Map.merge(profile_json(updated), %{
              email: updated.email,
              privacy_exceptions: Privacy.exceptions_map(updated)
            })
        })

      {:error, %Ecto.Changeset{} = changeset} ->
        conn
        |> put_status(:unprocessable_entity)
        |> json(%{errors: ErrorJSON.translate_errors(changeset)})
    end
  end

  defp profile_json(user) do
    %{
      id: user.id,
      pin: user.pin,
      display_name: user.display_name,
      bio_status: user.bio_status,
      avatar_url: user.avatar_url,
      presence: SyndicCore.PresenceTracker.effective_presence(user),
      last_seen_at: user.last_seen_at || user.updated_at,
      read_receipts_enabled: user.read_receipts_enabled,
      last_seen_privacy: user.last_seen_privacy,
      presence_privacy: user.presence_privacy,
      bio_privacy: user.bio_privacy
    }
  end
end
