defmodule SyndicCore.Accounts.UserToken do
  use Ecto.Schema
  import Ecto.Changeset

  @primary_key {:id, :binary_id, autogenerate: true}
  @foreign_key_type :binary_id

  schema "user_tokens" do
    belongs_to :user, SyndicCore.Accounts.User
    field :token, :string
    field :device_id, :string
    field :device_name, :string
    field :fcm_token, :string
    field :last_seen_at, :utc_datetime_usec
    field :revoked_at, :utc_datetime_usec

    timestamps(type: :utc_datetime_usec)
  end

  def changeset(user_token, attrs) do
    user_token
    |> cast(attrs, [
      :user_id,
      :token,
      :device_id,
      :device_name,
      :fcm_token,
      :last_seen_at,
      :revoked_at
    ])
    |> validate_required([:user_id, :token, :device_id])
    |> unique_constraint(:token)
  end
end
