defmodule SyndicCore.Feed.Projection do
  use Ecto.Schema
  import Ecto.Changeset

  @primary_key {:id, :binary_id, autogenerate: true}
  @foreign_key_type :binary_id

  schema "feed_projections" do
    belongs_to :viewer, SyndicCore.Accounts.User
    belongs_to :post, SyndicCore.Feed.Post
    belongs_to :author, SyndicCore.Accounts.User
    field :author_pin, :string
    field :author_display_name, :string
    field :content, :string
    field :media_url, :string
    field :media_type, :string
    field :location, :map
    field :mentions, {:array, :binary_id}, default: []
    field :published_at, :utc_datetime_usec

    timestamps(type: :utc_datetime_usec)
  end

  def changeset(projection, attrs) do
    projection
    |> cast(attrs, [
      :viewer_id,
      :post_id,
      :author_id,
      :author_pin,
      :author_display_name,
      :content,
      :media_url,
      :media_type,
      :location,
      :mentions,
      :published_at
    ])
    |> validate_required([:viewer_id, :post_id, :author_id, :content, :published_at])
    |> unique_constraint([:viewer_id, :post_id])
  end
end
