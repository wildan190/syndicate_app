defmodule SyndicCore.Repo.Migrations.CreateCirclesAndRelay do
  use Ecto.Migration

  def change do
    create table(:circles, primary_key: false) do
      add :id, :binary_id, primary_key: true
      add :name, :string, null: false
      add :kind, :string, null: false, default: "group"
      add :owner_id, references(:users, type: :binary_id, on_delete: :delete_all), null: false
      add :max_members, :integer, null: false, default: 30

      timestamps(type: :utc_datetime_usec)
    end

    create table(:circle_members, primary_key: false) do
      add :id, :binary_id, primary_key: true
      add :circle_id, references(:circles, type: :binary_id, on_delete: :delete_all), null: false
      add :user_id, references(:users, type: :binary_id, on_delete: :delete_all), null: false
      add :role, :string, null: false, default: "member"
      add :joined_at, :utc_datetime_usec

      timestamps(type: :utc_datetime_usec)
    end

    create unique_index(:circle_members, [:circle_id, :user_id])
    create index(:circle_members, [:user_id])

    create table(:messages, primary_key: false) do
      add :id, :binary_id, primary_key: true
      add :circle_id, references(:circles, type: :binary_id, on_delete: :delete_all), null: false
      add :sender_id, references(:users, type: :binary_id, on_delete: :delete_all), null: false
      add :kind, :string, null: false, default: "text"
      add :body, :text
      add :metadata, :map, default: %{}
      add :delivered_at, :utc_datetime_usec
      add :read_at, :utc_datetime_usec
      add :expires_at, :utc_datetime_usec

      timestamps(type: :utc_datetime_usec)
    end

    create index(:messages, [:circle_id, :inserted_at])
    create index(:messages, [:expires_at])
  end
end
