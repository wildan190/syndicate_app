defmodule SyndicCore.Accounts.PrivacyException do
  @moduledoc """
  Pengecualian per-kontak untuk setelan privacy (mode "kontak kecuali ...").
  Satu baris = satu kontak yang dikecualikan dari melihat field tertentu.
  """

  use Ecto.Schema
  import Ecto.Changeset

  @primary_key {:id, :binary_id, autogenerate: true}
  @foreign_key_type :binary_id

  @valid_fields ~w(bio presence last_seen)

  schema "privacy_exceptions" do
    field :field, :string
    belongs_to :user, SyndicCore.Accounts.User
    belongs_to :excluded_user, SyndicCore.Accounts.User, foreign_key: :excluded_user_id

    timestamps(type: :utc_datetime_usec)
  end

  def changeset(struct, attrs) do
    struct
    |> cast(attrs, [:user_id, :field, :excluded_user_id])
    |> validate_required([:user_id, :field, :excluded_user_id])
    |> validate_inclusion(:field, @valid_fields)
    |> unique_constraint([:user_id, :field, :excluded_user_id])
  end
end
