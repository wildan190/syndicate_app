defmodule SyndicCore.Repo.Migrations.SplitDirectChatsFromCircles do
  @moduledoc """
  Pemisahan domain: `circles` khusus chat GRUP (maks 30 anggota), sedangkan
  percakapan 2 orang pindah ke tabel baru `direct_chats`.

  Riwayat dipertahankan:
    * setiap circle `kind = 'direct'` menjadi baris `direct_chats` dengan id SAMA,
      sehingga `messages.circle_id` lama cukup direinterpretasi sebagai room id;
    * `messages` menambah kolom `room_type` ('circle' | 'direct');
    * baris circle direct + circle_members-nya dihapus setelah dipindahkan.
  """

  use Ecto.Migration

  def up do
    execute("""
    CREATE TABLE direct_chats (
      id uuid PRIMARY KEY,
      user_a_id uuid NOT NULL REFERENCES users(id) ON DELETE CASCADE,
      user_b_id uuid NOT NULL REFERENCES users(id) ON DELETE CASCADE,
      inserted_at timestamp NOT NULL DEFAULT now(),
      updated_at timestamp NOT NULL DEFAULT now()
    )
    """)

    execute("CREATE INDEX direct_chats_user_a_idx ON direct_chats (user_a_id)")
    execute("CREATE INDEX direct_chats_user_b_idx ON direct_chats (user_b_id)")
    execute("""
    CREATE UNIQUE INDEX direct_chats_pair_idx
    ON direct_chats (LEAST(user_a_id, user_b_id), GREATEST(user_a_id, user_b_id))
    """)

    execute("ALTER TABLE messages ADD COLUMN room_type varchar NOT NULL DEFAULT 'circle'")

    # Pindahkan circle direct -> direct_chats (id dipertahankan).
    execute("""
    INSERT INTO direct_chats (id, user_a_id, user_b_id, inserted_at, updated_at)
    SELECT c.id,
           MIN(m.user_id),
           MAX(m.user_id),
           COALESCE(c.inserted_at, now()),
           COALESCE(c.updated_at, now())
    FROM circles c
    JOIN circle_members m ON m.circle_id = c.id
    WHERE c.kind = 'direct'
    GROUP BY c.id, c.inserted_at, c.updated_at
    HAVING COUNT(m.user_id) = 2 AND MIN(m.user_id) <> MAX(m.user_id)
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

    # Hapus pesan direct yang rusak (circle direct dengan anggota != 2) lalu
    # bersihkan baris circle direct & keanggotaannya.
    execute("""
    DELETE FROM messages
    WHERE circle_id IN (SELECT id FROM circles WHERE kind = 'direct')
    """)

    execute("""
    DELETE FROM circle_members
    WHERE circle_id IN (SELECT id FROM circles WHERE kind = 'direct')
    """)

    execute("DELETE FROM circles WHERE kind = 'direct'")

    # Puluhan templat lama memakai default 'group'; pastikan konsisten.
    execute("ALTER TABLE circles ALTER COLUMN kind SET DEFAULT 'group'")
  end

  def down do
    # Rollback best-effort: circle direct dibuat ulang dari direct_chats dan
    # pesan direct dikembalikan sebagai pesan circle.
    execute("""
    INSERT INTO circles (id, name, kind, owner_id, max_members, inserted_at, updated_at)
    SELECT dc.id, COALESCE(ua.display_name, ub.display_name, 'Direct'), 'direct',
           dc.user_a_id, 2, dc.inserted_at, dc.updated_at
    FROM direct_chats dc
    JOIN users ua ON ua.id = dc.user_a_id
    JOIN users ub ON ub.id = dc.user_b_id
    ON CONFLICT (id) DO NOTHING
    """)

    execute("""
    INSERT INTO circle_members (id, circle_id, user_id, role, joined_at, inserted_at, updated_at)
    SELECT gen_random_uuid(), dc.id, dc.user_a_id, 'owner', dc.inserted_at, dc.inserted_at, dc.updated_at
    FROM direct_chats dc
    UNION ALL
    SELECT gen_random_uuid(), dc.id, dc.user_b_id, 'member', dc.inserted_at, dc.inserted_at, dc.updated_at
    FROM direct_chats dc
    """)

    execute("""
    UPDATE messages SET room_type = 'circle'
    WHERE circle_id IN (SELECT id FROM direct_chats)
    """)

    execute("DROP TABLE IF EXISTS direct_chats")
    execute("ALTER TABLE messages ADD CONSTRAINT messages_circle_id_fkey FOREIGN KEY (circle_id) REFERENCES circles(id) ON DELETE CASCADE")
    execute("DROP INDEX IF EXISTS messages_room_idx")
    execute("ALTER TABLE messages DROP COLUMN IF EXISTS room_type")
  end
end
