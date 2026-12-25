defmodule SyndicCore.Accounts.AuditLog do
  use Ecto.Schema
  import Ecto.Changeset

  @primary_key {:id, :binary_id, autogenerate: true}
  @foreign_key_type :binary_id

  schema "audit_logs" do
    field :event_id, :binary_id
    field :event_type, :string
    field :actor_id, :string
    field :metadata, :map, default: %{}

    timestamps(type: :utc_datetime_usec)
  end

  def changeset(log, attrs) do
    log
    |> cast(attrs, [:event_id, :event_type, :actor_id, :metadata])
    |> validate_required([:event_id, :event_type])
  end
end
