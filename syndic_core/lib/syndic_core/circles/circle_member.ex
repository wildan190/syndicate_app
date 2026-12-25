defmodule SyndicCore.Circles.CircleMember do
  use Ecto.Schema
  import Ecto.Changeset

  @primary_key {:id, :binary_id, autogenerate: true}
  @foreign_key_type :binary_id

  @valid_roles ~w(owner admin member)

  schema "circle_members" do
    belongs_to :circle, SyndicCore.Circles.Circle
    belongs_to :user, SyndicCore.Accounts.User
    field :role, :string, default: "member"
    field :joined_at, :utc_datetime_usec

    timestamps(type: :utc_datetime_usec)
  end

  def changeset(member, attrs) do
    member
    |> cast(attrs, [:circle_id, :user_id, :role, :joined_at])
    |> validate_required([:circle_id, :user_id, :role])
    |> validate_inclusion(:role, @valid_roles)
    |> unique_constraint([:circle_id, :user_id])
  end
end
