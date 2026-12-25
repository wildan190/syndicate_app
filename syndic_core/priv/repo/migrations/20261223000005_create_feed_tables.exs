defmodule SyndicCore.Repo.Migrations.CreateFeedTables do
  use Ecto.Migration

  def change do
    create table(:feed_posts, primary_key: false) do
      add :id, :binary_id, primary_key: true
      add :author_id, references(:users, type: :binary_id, on_delete: :delete_all), null: false
      add :content, :text, null: false
      add :media_url, :string
      add :visibility, :string, null: false, default: "accepted_contacts"

      timestamps(type: :utc_datetime_usec)
    end

    create index(:feed_posts, [:author_id])

    create table(:feed_projections, primary_key: false) do
      add :id, :binary_id, primary_key: true
      add :viewer_id, references(:users, type: :binary_id, on_delete: :delete_all), null: false
      add :post_id, references(:feed_posts, type: :binary_id, on_delete: :delete_all), null: false
      add :author_id, references(:users, type: :binary_id, on_delete: :delete_all), null: false
      add :author_pin, :string
      add :author_display_name, :string
      add :content, :text, null: false
      add :media_url, :string
      add :published_at, :utc_datetime_usec, null: false

      timestamps(type: :utc_datetime_usec)
    end

    create unique_index(:feed_projections, [:viewer_id, :post_id])
    create index(:feed_projections, [:viewer_id, :published_at])
  end
end
