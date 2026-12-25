defmodule SyndicCore.Repo.Migrations.AddBioPrivacyAndExceptions do
  use Ecto.Migration

  def change do
    alter table(:users) do
      add :bio_privacy, :string, default: "everyone", null: false
    end

    create table(:privacy_exceptions, primary_key: false) do
      add :id, :binary_id, primary_key: true
      add :user_id, references(:users, type: :binary_id, on_delete: :delete_all), null: false
      add :field, :string, null: false
      add :excluded_user_id, references(:users, type: :binary_id, on_delete: :delete_all), null: false

      timestamps(type: :utc_datetime_usec)
    end

    create unique_index(:privacy_exceptions, [:user_id, :field, :excluded_user_id])
    create index(:privacy_exceptions, [:user_id])
  end
end
