defmodule SyndicCore.Repo.Migrations.CreateFeedLikes do
  use Ecto.Migration

  def change do
    create table(:feed_likes, primary_key: false) do
      add :id, :binary_id, primary_key: true
      add :post_id, references(:feed_posts, type: :binary_id, on_delete: :delete_all), null: false
      add :user_id, references(:users, type: :binary_id, on_delete: :delete_all), null: false

      timestamps(type: :utc_datetime_usec)
    end

    create unique_index(:feed_likes, [:post_id, :user_id])
    create index(:feed_likes, [:post_id])
  end
end
