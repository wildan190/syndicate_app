defmodule SyndicCore.Repo.Migrations.AddFcmTokenToUserTokens do
  use Ecto.Migration

  def change do
    alter table(:user_tokens) do
      add :fcm_token, :text
    end

    create unique_index(:user_tokens, [:fcm_token])
  end
end
