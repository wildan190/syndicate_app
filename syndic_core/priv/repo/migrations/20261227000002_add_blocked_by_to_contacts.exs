defmodule SyndicCore.Repo.Migrations.AddBlockedByToContacts do
  use Ecto.Migration

  def change do
    alter table(:contacts) do
      add :blocked_by_id, references(:users, type: :binary_id, on_delete: :nilify_all)
    end

    create index(:contacts, [:blocked_by_id])
  end
end
