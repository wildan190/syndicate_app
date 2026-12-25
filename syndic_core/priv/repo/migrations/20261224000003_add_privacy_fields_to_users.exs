defmodule SyndicCore.Repo.Migrations.AddPrivacyFieldsToUsers do
  use Ecto.Migration

  def change do
    alter table(:users) do
      add :read_receipts_enabled, :boolean, default: true, null: false
      add :last_seen_privacy, :string, default: "everyone", null: false
      add :presence_privacy, :string, default: "everyone", null: false
    end
  end
end
