defmodule SyndicCore.Relay.Message do
  use Ecto.Schema
  import Ecto.Changeset

  @primary_key {:id, :binary_id, autogenerate: true}
  @foreign_key_type :binary_id

  @valid_kinds ~w(text ping media voice)

  schema "messages" do
    belongs_to :circle, SyndicCore.Circles.Circle
    belongs_to :sender, SyndicCore.Accounts.User
    field :kind, :string, default: "text"
    field :body, :string
    field :metadata, :map, default: %{}
    field :delivered_at, :utc_datetime_usec
    field :read_at, :utc_datetime_usec
    field :expires_at, :utc_datetime_usec

    timestamps(type: :utc_datetime_usec)
  end

  def changeset(message, attrs) do
    message
    |> cast(attrs, [
      :circle_id,
      :sender_id,
      :kind,
      :body,
      :metadata,
      :delivered_at,
      :read_at,
      :expires_at
    ])
    |> validate_required([:circle_id, :sender_id, :kind])
    |> validate_inclusion(:kind, @valid_kinds)
  end
end
