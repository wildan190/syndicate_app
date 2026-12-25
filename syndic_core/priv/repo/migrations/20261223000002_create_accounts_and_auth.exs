defmodule SyndicCore.Repo.Migrations.CreateAccountsAndAuth do
  use Ecto.Migration

  def change do
    create table(:users, primary_key: false) do
      add :id, :binary_id, primary_key: true
      add :email, :string, null: false
      add :password_hash, :string, null: false
      add :pin, :string, size: 8, null: false
      add :display_name, :string, null: false
      add :bio_status, :string, default: "Available on Syndic"
      add :avatar_url, :string
      add :presence, :string, null: false, default: "offline"

      timestamps(type: :utc_datetime_usec)
    end

    create unique_index(:users, [:email])
    create unique_index(:users, [:pin])

    create table(:user_tokens, primary_key: false) do
      add :id, :binary_id, primary_key: true
      add :user_id, references(:users, type: :binary_id, on_delete: :delete_all), null: false
      add :token, :string, null: false
      add :device_id, :string, null: false
      add :device_name, :string
      add :last_seen_at, :utc_datetime_usec
      add :revoked_at, :utc_datetime_usec

      timestamps(type: :utc_datetime_usec)
    end

    create unique_index(:user_tokens, [:token])
    create index(:user_tokens, [:user_id, :device_id])

    create table(:audit_logs, primary_key: false) do
      add :id, :binary_id, primary_key: true
      add :event_id, :binary_id, null: false
      add :event_type, :string, null: false
      add :actor_id, :string
      add :metadata, :map, default: %{}

      timestamps(type: :utc_datetime_usec)
    end

    create index(:audit_logs, [:event_type])
    create index(:audit_logs, [:actor_id])
  end
end
