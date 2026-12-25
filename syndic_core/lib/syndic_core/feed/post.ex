defmodule SyndicCore.Feed.Post do
  use Ecto.Schema
  import Ecto.Changeset

  @primary_key {:id, :binary_id, autogenerate: true}
  @foreign_key_type :binary_id

  schema "feed_posts" do
    belongs_to :author, SyndicCore.Accounts.User
    field :content, :string
    field :media_url, :string
    field :visibility, :string, default: "accepted_contacts"

    timestamps(type: :utc_datetime_usec)
  end

  def changeset(post, attrs) do
    post
    |> cast(attrs, [:author_id, :content, :media_url, :visibility])
    |> validate_required([:author_id, :content])
    |> validate_length(:content, min: 1, max: 1000)
  end
end
