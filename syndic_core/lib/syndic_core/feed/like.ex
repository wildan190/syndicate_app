defmodule SyndicCore.Feed.Like do
  use Ecto.Schema
  import Ecto.Changeset

  @primary_key {:id, :binary_id, autogenerate: true}
  @foreign_key_type :binary_id

  schema "feed_likes" do
    belongs_to :post, SyndicCore.Feed.Post
    belongs_to :user, SyndicCore.Accounts.User

    timestamps(type: :utc_datetime_usec)
  end

  def changeset(like, attrs) do
    like
    |> cast(attrs, [:post_id, :user_id])
    |> validate_required([:post_id, :user_id])
    |> unique_constraint([:post_id, :user_id])
  end
end
