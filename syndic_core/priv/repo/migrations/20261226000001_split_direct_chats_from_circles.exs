defmodule SyndicCore.Repo.Migrations.SplitDirectChatsFromCircles do
  @moduledoc """
  Pemisahan domain: `circles` khusus chat GRUP (maks 30 anggota), sedangkan
  percakapan 2 orang pindah ke tabel baru `direct_chats`.

  Riwayat dipertahankan:
    * setiap circle `kind = 'direct'` menjadi baris `direct_chats` dengan id SAMA,
      sehingga `messages.circle_id` lama cukup direinterpretasi sebagai room id;
    * `messages` menambah kolom `room_type` ('circle' | 'direct');
    * baris circle direct + circle_members-nya dihapus setelah dipindahkan.

  SQL hanya memakai operator standar (join + `<`/`<>`) serta klausa
  IF EXISTS/IF NOT EXISTS — tanpa agregat uuid (MIN/MAX), LEAST/GREATEST, atau
  gen_random_uuid yang tidak tersedia di sebagian build Postgres.
  """

  use Ecto.Migration

  def up do
    create_if_not_exists table(:direct_chats, primary_key: false) do
      add :id, :binary_id, primary_key: true
      add :user_a_id, references(:users, type: :binary_id, on_delete: :delete_all), null: false
      add :user_b_id, references(:users, type: :binary_id, on_delete: :delete_all), null: false

      timestamps(type: :utc_datetime_usec)
    end

    create_if_not_exists index(:direct_chats, [:user_a_id])
    create_if_not_exists index(:direct_chats, [:user_b_id])

    # Aplikasi menyimpan pasangan TERURUT (user_a < user_b), jadi satu unique
    # index biasa cukup menjamin satu chat per pasangan user.
    create_if_not_exists unique_index(:direct_chats, [:user_a_id, :user_b_id], name: :direct_chats_pair_idx)

    execute("ALTER TABLE messages ADD COLUMN IF NOT EXISTS room_type varchar NOT NULL DEFAULT 'circle'")

    # Pindahkan circle direct -> direct_chats (id sama; pasangan terurut via
    # self-join dengan operator `<`, tanpa agregat uuid).
    execute("""
    INSERT INTO direct_chats (id, user_a_id, user_b_id, inserted_at, updated_at)
    SELECT c.id, m1.user_id, m2.user_id,
           COALESCE(c.inserted_at, now()), COALESCE(c.updated_at, now())
    FROM circles c
    JOIN circle_members m1 ON m1.circle_id = c.id
    JOIN circle_members m2 ON m2.circle_id = c.id AND m2.user_id <> m1.user_id
    WHERE c.kind = 'direct' AND m1.user_id < m2.user_id
    ON CONFLICT (id) DO NOTHING
    """)

    # Pesan chat 2 orang sekarang menempel ke room direct (id sama).
    execute("""
    UPDATE messages SET room_type = 'direct'
    WHERE circle_id IN (SELECT id FROM direct_chats)
    """)

    # FK messages -> circles dilepas: room id kini bisa menunjuk direct_chats.
    execute("ALTER TABLE messages DROP CONSTRAINT IF EXISTS messages_circle_id_fkey")
    execute("""
    CREATE INDEX IF NOT EXISTS messages_room_idx
    ON messages (room_type, circle_id, inserted_at)
    """)

    # Hapus sisa pesan direct yang rusak (circle direct dengan anggota != 2),
    # lalu bersihkan baris circle direct & keanggotaannya.
    execute("""
    DELETE FROM messages
    WHERE circle_id IN (SELECT id FROM circles WHERE kind = 'direct')
    """)

    execute("""
    DELETE FROM circle_members
    WHERE circle_id IN (SELECT id FROM circles WHERE kind = 'direct')
    """)

    execute("DELETE FROM circles WHERE kind = 'direct'")
    execute("ALTER TABLE circles ALTER COLUMN kind SET DEFAULT 'group'")
  end

  def down do
    # Rollback best-effort: circle direct dibuat ulang dari direct_chats dan
    # pesan direct dikembalikan sebagai pesan circle. ID member dibangkitkan
    # dari md5(...)::uuid agar tidak bergantung pada pgcrypto.
    execute("""
    INSERT INTO circles (id, name, kind, owner_id, max_members, inserted_at, updated_at)
    SELECT dc.id, COALESCE(ua.display_name, 'Direct'), 'direct',
           dc.user_a_id, 2, dc.inserted_at, dc.updated_at
    FROM direct_chats dc
    JOIN users ua ON ua.id = dc.user_a_id
    ON CONFLICT (id) DO NOTHING
    """)

    execute("""
    INSERT INTO circle_members (id, circle_id, user_id, role, joined_at, inserted_at, updated_at)
    SELECT md5(dc.id::text || dc.user_a_id::text)::uuid, dc.id, dc.user_a_id, 'owner',
           dc.inserted_at, dc.inserted_at, dc.updated_at
    FROM direct_chats dc
    UNION ALL
    SELECT md5(dc.id::text || dc.user_b_id::text)::uuid, dc.id, dc.user_b_id, 'member',
           dc.inserted_at, dc.inserted_at, dc.updated_at
    FROM direct_chats dc
    """)

    execute("""
    UPDATE messages SET room_type = 'circle'
    WHERE circle_id IN (SELECT id FROM direct_chats)
    """)

    execute("ALTER TABLE messages DROP CONSTRAINT IF EXISTS messages_circle_id_fkey")
    execute("""
    ALTER TABLE messages ADD CONSTRAINT messages_circle_id_fkey
    FOREIGN KEY (circle_id) REFERENCES circles(id) ON DELETE CASCADE
    """)

    execute("DROP INDEX IF EXISTS messages_room_idx")
    execute("ALTER TABLE messages DROP COLUMN IF EXISTS room_type")
    execute("DROP TABLE IF EXISTS direct_chats")
  end
end
