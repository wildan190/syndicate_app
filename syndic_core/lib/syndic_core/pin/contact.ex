defmodule SyndicCore.Pin.Contact do
  use Ecto.Schema
  import Ecto.Changeset

  @primary_key {:id, :binary_id, autogenerate: true}
  @foreign_key_type :binary_id

  @valid_statuses ~w(pending accepted rejected blocked)

  schema "contacts" do
    belongs_to :requester, SyndicCore.Accounts.User
    belongs_to :recipient, SyndicCore.Accounts.User
    belongs_to :blocked_by, SyndicCore.Accounts.User
    field :status, :string, default: "pending"
    field :accepted_at, :utc_datetime_usec

    timestamps(type: :utc_datetime_usec)
  end

  def changeset(contact, attrs) do
    contact
    |> cast(attrs, [:requester_id, :recipient_id, :status, :accepted_at, :blocked_by_id])
    |> validate_required([:requester_id, :recipient_id, :status])
    |> validate_inclusion(:status, @valid_statuses)
    |> unique_constraint([:requester_id, :recipient_id])
  end
end
