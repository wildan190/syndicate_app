defmodule SyndicCore.Repo.Migrations.AddLowLatencyIndexes do
  use Ecto.Migration

  def change do
    # Partial index keeps Outbox polling O(1) regardless of historical published events
    create_if_not_exists index(:outbox_events, [:inserted_at],
                           where: "status = 'pending'",
                           name: :outbox_events_pending_idx
                         )

    # Partial index speeds up Bearer token + device_id lookups on every AuthPlug/Socket connect
    create_if_not_exists index(:user_tokens, [:token, :device_id],
                           where: "revoked_at IS NULL",
                           name: :user_tokens_active_token_idx
                         )
  end
end
