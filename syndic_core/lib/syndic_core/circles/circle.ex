defmodule SyndicCore.Circles.Circle do
  use Ecto.Schema
  import Ecto.Changeset

  @primary_key {:id, :binary_id, autogenerate: true}
  @foreign_key_type :binary_id

  @valid_kinds ~w(direct group)

  schema "circles" do
    field :name, :string
    field :kind, :string, default: "group"
    belongs_to :owner, SyndicCore.Accounts.User
    field :max_members, :integer, default: 30

    has_many :members, SyndicCore.Circles.CircleMember
    timestamps(type: :utc_datetime_usec)
  end

  def changeset(circle, attrs) do
    circle
    |> cast(attrs, [:name, :kind, :owner_id, :max_members])
    |> validate_required([:name, :kind, :owner_id])
    |> validate_inclusion(:kind, @valid_kinds)
    |> validate_number(:max_members, greater_than_or_equal_to: 2, less_than_or_equal_to: 30)
  end
end
