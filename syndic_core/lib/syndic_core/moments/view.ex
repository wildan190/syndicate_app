defmodule SyndicCore.Moments.View do
  use Ecto.Schema

  @primary_key {:id, :binary_id, autogenerate: true}
  @foreign_key_type :binary_id

  schema "moment_views" do
    belongs_to :moment, SyndicCore.Moments.Story
    belongs_to :viewer, SyndicCore.Accounts.User

    timestamps(type: :utc_datetime_usec)
  end
end
