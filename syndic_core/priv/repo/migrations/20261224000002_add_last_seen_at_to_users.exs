defmodule SyndicCore.Repo.Migrations.AddLastSeenAtToUsers do
  use Ecto.Migration

  def change do
    alter table(:users) do
      add :last_seen_at, :utc_datetime_usec
    end
  end
end
