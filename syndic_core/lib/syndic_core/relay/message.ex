defmodule SyndicCore.Relay.Message do
  use Ecto.Schema
  import Ecto.Changeset

  @primary_key {:id, :binary_id, autogenerate: true}
  @foreign_key_type :binary_id

  @valid_kinds ~w(text ping media voice)

  schema "messages" do
    # Ruang percakapan: "circle" (grup) atau "direct" (chat 2 orang).
    # Kolom fisik tetap `circle_id` demi kompatibilitas migrasi; nilainya adalah
    # id room terkait (circles.id atau direct_chats.id).
    field :room_type, :string, default: "circle"
    field :room_id, :binary_id, source: :circle_id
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
      :room_type,
      :room_id,
      :sender_id,
      :kind,
      :body,
      :metadata,
      :delivered_at,
      :read_at,
      :expires_at
    ])
    |> validate_required([:room_type, :room_id, :sender_id, :kind])
    |> validate_inclusion(:room_type, ~w(circle direct))
    |> validate_inclusion(:kind, @valid_kinds)
  end
end
