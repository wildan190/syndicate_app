defmodule SyndicCore.Repo.Migrations.PrepareMomentsAndFeedMetadata do
  use Ecto.Migration

  def change do
    alter table(:feed_posts) do
      add :media_type, :string
      add :location, :map
      add :mentions, {:array, :binary_id}, null: false, default: []
    end

    alter table(:feed_projections) do
      add :media_type, :string
      add :location, :map
      add :mentions, {:array, :binary_id}, null: false, default: []
    end

    create table(:moments, primary_key: false) do
      add :id, :binary_id, primary_key: true
      add :author_id, references(:users, type: :binary_id, on_delete: :delete_all), null: false
      add :content, :string, null: false, default: ""
      add :media_url, :string
      add :media_type, :string
      add :location, :map
      add :mentions, {:array, :binary_id}, null: false, default: []
      add :expires_at, :utc_datetime_usec, null: false

      timestamps(type: :utc_datetime_usec)
    end

    create index(:moments, [:author_id, :expires_at])
    create index(:moments, [:expires_at])

    create table(:moment_views, primary_key: false) do
      add :id, :binary_id, primary_key: true
      add :moment_id, references(:moments, type: :binary_id, on_delete: :delete_all), null: false
      add :viewer_id, references(:users, type: :binary_id, on_delete: :delete_all), null: false

      timestamps(type: :utc_datetime_usec)
    end

    create unique_index(:moment_views, [:moment_id, :viewer_id])
    create index(:moment_views, [:viewer_id, :moment_id])
  end
end
