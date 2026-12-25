defmodule SyndicCore.Repo.Migrations.CreateEdaOutboxTables do
  use Ecto.Migration

  def change do
    create table(:outbox_events, primary_key: false) do
      add :id, :binary_id, primary_key: true
      add :event_id, :binary_id, null: false
      add :event_type, :string, null: false
      add :version, :integer, null: false, default: 1
      add :aggregate_type, :string, null: false
      add :aggregate_id, :string, null: false
      add :actor_id, :string
      add :correlation_id, :string
      add :payload, :map, default: %{}
      add :status, :string, null: false, default: "pending"
      add :attempts, :integer, null: false, default: 0
      add :published_at, :utc_datetime_usec
      add :error_message, :text

      timestamps(type: :utc_datetime_usec)
    end

    create unique_index(:outbox_events, [:event_id])
    create index(:outbox_events, [:status, :inserted_at])

    create table(:processed_events, primary_key: false) do
      add :id, :binary_id, primary_key: true
      add :consumer_name, :string, null: false
      add :event_id, :binary_id, null: false
      add :processed_at, :utc_datetime_usec, null: false
    end

    create unique_index(:processed_events, [:consumer_name, :event_id])

    create table(:dead_letter_events, primary_key: false) do
      add :id, :binary_id, primary_key: true
      add :consumer_name, :string, null: false
      add :event_id, :binary_id, null: false
      add :event_type, :string, null: false
      add :payload, :map, default: %{}
      add :error_reason, :text, null: false
      add :failed_at, :utc_datetime_usec, null: false

      timestamps(type: :utc_datetime_usec)
    end

    create index(:dead_letter_events, [:consumer_name, :failed_at])
  end
end
