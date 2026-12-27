defmodule SyndicCore.Accounts.User do
  use Ecto.Schema
  import Ecto.Changeset

  @primary_key {:id, :binary_id, autogenerate: true}
  @foreign_key_type :binary_id

  @valid_presences ~w(online available busy away brb offline)
  @valid_privacy ~w(everyone contacts contacts_except nobody)

  schema "users" do
    field :email, :string
    field :password, :string, virtual: true, redact: true
    field :password_hash, :string, redact: true
    field :pin, :string
    field :display_name, :string
    field :bio_status, :string, default: "Available on Syndic"
    field :avatar_url, :string
    field :presence, :string, default: "offline"
    field :last_seen_at, :utc_datetime_usec
    field :read_receipts_enabled, :boolean, default: true
    field :last_seen_privacy, :string, default: "everyone"
    field :presence_privacy, :string, default: "everyone"
    field :bio_privacy, :string, default: "everyone"

    timestamps(type: :utc_datetime_usec)
  end

  def registration_changeset(user, attrs) do
    user
    |> cast(attrs, [:email, :password, :display_name, :pin, :bio_status, :avatar_url])
    |> validate_required([:email, :password, :display_name, :pin])
    |> update_change(:email, &String.downcase(String.trim(&1)))
    |> validate_format(:email, ~r/^[^\s]+@[^\s]+$/)
    |> validate_length(:password, min: 6, max: 72)
    |> validate_length(:pin, is: 8)
    |> put_password_hash()
    |> unique_constraint(:email)
    |> unique_constraint(:pin)
  end

  def profile_changeset(user, attrs) do
    now = DateTime.utc_now()
    attrs_with_seen = Map.put_new(attrs, "last_seen_at", now)

    user
    |> cast(attrs_with_seen, [
      :display_name,
      :bio_status,
      :avatar_url,
      :presence,
      :last_seen_at,
      :read_receipts_enabled,
      :last_seen_privacy,
      :presence_privacy,
      :bio_privacy
    ])
    |> validate_length(:display_name, min: 1, max: 50)
    |> validate_length(:bio_status, max: 160)
    |> validate_inclusion(:presence, @valid_presences)
    |> validate_inclusion(:last_seen_privacy, @valid_privacy)
    |> validate_inclusion(:presence_privacy, @valid_privacy)
    |> validate_inclusion(:bio_privacy, @valid_privacy)
  end

  defp put_password_hash(
         %Ecto.Changeset{valid?: true, changes: %{password: password}} = changeset
       ) do
    put_change(changeset, :password_hash, Pbkdf2.hash_pwd_salt(password))
  end

  defp put_password_hash(changeset), do: changeset
end
