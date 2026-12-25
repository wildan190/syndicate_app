package com.jetamp.syndicate_app.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File

/**
 * Local SQLite storage + on-device media cache (optimized like WhatsApp: plaintext local storage for maximum scroll & query performance, transit encryption over WSS/TLS).
 */
class SyndicLocalStore(private val context: Context) :
    SQLiteOpenHelper(context, "syndic_local.db", null, 7) {

    val mediaCacheDir: File by lazy {
        File(context.filesDir, "media_cache").apply { if (!exists()) mkdirs() }
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE circles (
                id TEXT PRIMARY KEY,
                name TEXT NOT NULL,
                kind TEXT NOT NULL,
                owner_id TEXT NOT NULL,
                max_members INTEGER NOT NULL,
                member_count INTEGER NOT NULL,
                is_pinned INTEGER NOT NULL DEFAULT 0,
                is_archived INTEGER NOT NULL DEFAULT 0,
                updated_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE messages (
                id TEXT PRIMARY KEY,
                room_type TEXT NOT NULL DEFAULT 'circle',
                circle_id TEXT NOT NULL,
                sender_id TEXT NOT NULL,
                kind TEXT NOT NULL,
                body TEXT NOT NULL,
                media_url TEXT,
                media_key TEXT,
                mime_type TEXT,
                file_name TEXT,
                size_bytes INTEGER DEFAULT 0,
                local_path TEXT,
                delivered_at TEXT,
                read_at TEXT,
                inserted_at TEXT NOT NULL,
                duration_ms INTEGER DEFAULT 0,
                waveform TEXT,
                iv TEXT,
                voice_storage_key TEXT
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_messages_circle ON messages(room_type, circle_id, inserted_at)")

        // Snapshot anggota circle (khususnya peer chat direct) agar daftar chat bisa
        // menampilkan NAMA lawan bicara, bukan nama circle yang disimpan server.
        db.execSQL(
            """
            CREATE TABLE circle_members (
                circle_id TEXT NOT NULL,
                user_id TEXT NOT NULL,
                pin TEXT NOT NULL DEFAULT '',
                display_name TEXT NOT NULL DEFAULT '',
                presence TEXT NOT NULL DEFAULT 'offline',
                avatar_url TEXT,
                last_seen_at TEXT,
                PRIMARY KEY (circle_id, user_id)
            )
            """.trimIndent()
        )

        // Chat pribadi 2 orang: terpisah dari circles (domain server /api/directs).
        db.execSQL(
            """
            CREATE TABLE directs (
                room_id TEXT NOT NULL,
                peer_id TEXT NOT NULL,
                peer_pin TEXT NOT NULL DEFAULT '',
                peer_name TEXT NOT NULL DEFAULT '',
                peer_presence TEXT NOT NULL DEFAULT 'offline',
                peer_avatar_url TEXT,
                peer_last_seen_at TEXT,
                updated_at INTEGER NOT NULL,
                PRIMARY KEY (room_id, peer_id)
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE hidden_messages (
                message_id TEXT PRIMARY KEY,
                circle_id TEXT NOT NULL
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE feed_cache (
                id TEXT PRIMARY KEY,
                author_id TEXT NOT NULL,
                author_pin TEXT NOT NULL,
                author_display_name TEXT NOT NULL,
                author_avatar_url TEXT,
                content TEXT NOT NULL,
                media_url TEXT,
                published_at TEXT NOT NULL,
                likes_count INTEGER DEFAULT 0,
                liked_by_me INTEGER DEFAULT 0
            )
            """.trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE circles ADD COLUMN is_pinned INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE circles ADD COLUMN is_archived INTEGER NOT NULL DEFAULT 0")
        }
        if (oldVersion < 3) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS feed_cache (
                    id TEXT PRIMARY KEY,
                    author_id TEXT NOT NULL,
                    author_pin TEXT NOT NULL,
                    author_display_name TEXT NOT NULL,
                    author_avatar_url TEXT,
                    content TEXT NOT NULL,
                    media_url TEXT,
                    published_at TEXT NOT NULL,
                    likes_count INTEGER DEFAULT 0,
                    liked_by_me INTEGER DEFAULT 0
                )
                """.trimIndent()
            )
        }
        if (oldVersion < 4) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS hidden_messages (
                    message_id TEXT PRIMARY KEY,
                    circle_id TEXT NOT NULL
                )
                """.trimIndent()
            )
        }
        if (oldVersion < 5) {
            // Kolom voice note (kind == "voice").
            db.execSQL("ALTER TABLE messages ADD COLUMN duration_ms INTEGER DEFAULT 0")
            db.execSQL("ALTER TABLE messages ADD COLUMN waveform TEXT")
            db.execSQL("ALTER TABLE messages ADD COLUMN iv TEXT")
            db.execSQL("ALTER TABLE messages ADD COLUMN voice_storage_key TEXT")
        }
        if (oldVersion < 6) {
            // Snapshot anggota circle: sumber nama lawan bicara untuk chat direct
            // (nama circle di server mengikuti siapa pembuatnya, jadi tidak bisa
            // diandalkan sebagai nama peer di kedua sisi).
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS circle_members (
                    circle_id TEXT NOT NULL,
                    user_id TEXT NOT NULL,
                    pin TEXT NOT NULL DEFAULT '',
                    display_name TEXT NOT NULL DEFAULT '',
                    presence TEXT NOT NULL DEFAULT 'offline',
                    avatar_url TEXT,
                    last_seen_at TEXT,
                    PRIMARY KEY (circle_id, user_id)
                )
                """.trimIndent()
            )
        }
        if (oldVersion < 7) {
            // Pemisahan domain: circle = grup saja; chat 2 orang pindah ke
            // direct chats (tabel `directs`) baik di server maupun lokal.
            db.execSQL("ALTER TABLE messages ADD COLUMN room_type TEXT NOT NULL DEFAULT 'circle'")
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS directs (
                    room_id TEXT NOT NULL,
                    peer_id TEXT NOT NULL,
                    peer_pin TEXT NOT NULL DEFAULT '',
                    peer_name TEXT NOT NULL DEFAULT '',
                    peer_presence TEXT NOT NULL DEFAULT 'offline',
                    peer_avatar_url TEXT,
                    peer_last_seen_at TEXT,
                    updated_at INTEGER NOT NULL,
                    PRIMARY KEY (room_id, peer_id)
                )
                """.trimIndent()
            )
            // Pindahkan baris circles kind='direct' (beserta anggotanya) ke directs.
            // Kedua anggota disimpan agar peer dapat dipilih relatif terhadap user
            // yang sedang login saat dibaca kembali.
            db.execSQL(
                """
                INSERT OR REPLACE INTO directs (
                    room_id, peer_id, peer_pin, peer_name, peer_presence,
                    peer_avatar_url, peer_last_seen_at, updated_at
                )
                SELECT c.id, m.user_id, m.pin, m.display_name,
                       COALESCE(m.presence, 'offline'), m.avatar_url, m.last_seen_at,
                       c.updated_at
                FROM circles c
                JOIN circle_members m ON m.circle_id = c.id
                WHERE c.kind = 'direct'
                """.trimIndent()
            )
            // Pesan lama milik direct kini berlabel room_type 'direct'.
            db.execSQL(
                """
                UPDATE messages SET room_type = 'direct'
                WHERE circle_id IN (SELECT id FROM circles WHERE kind = 'direct')
                """.trimIndent()
            )
            db.execSQL("DELETE FROM circle_members WHERE circle_id IN (SELECT id FROM circles WHERE kind = 'direct')")
            db.execSQL("DELETE FROM circles WHERE kind = 'direct'")
        }
    }

    fun upsertCircles(circles: List<CircleItem>) {
        val db = writableDatabase
        val now = System.currentTimeMillis()
        db.beginTransaction()
        try {
            circles.forEach { c ->
                val flags = getCircleFlags(db, c.id)
                val cv = ContentValues().apply {
                    put("id", c.id)
                    put("name", c.name)
                    put("kind", c.kind)
                    put("owner_id", c.ownerId)
                    put("max_members", c.maxMembers)
                    put("member_count", c.memberCount)
                    put("is_pinned", if (flags.first) 1 else 0)
                    put("is_archived", if (flags.second) 1 else 0)
                    put("updated_at", now)
                }
                db.insertWithOnConflict("circles", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
                replaceMembers(db, c.id, c.members)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /**
     * Menyinkronkan daftar circle dengan server: upsert circle terbaru lalu HAPUS circle lokal
     * yang tidak lagi ada di server. Mencegah chat basi (mis. sisa akun lain / DB server yang
     * sudah reset) tetap muncul dan mengirim pesan ke circle yang user bukan member -> 403.
     */
    fun syncCircles(circles: List<CircleItem>) {
        val db = writableDatabase
        val now = System.currentTimeMillis()
        val keepIds = circles.map { it.id }.toSet()
        db.beginTransaction()
        try {
            val stale = mutableListOf<String>()
            db.rawQuery("SELECT id FROM circles", null).use { c ->
                while (c.moveToNext()) {
                    val id = c.getString(0)
                    if (id !in keepIds) stale.add(id)
                }
            }
            stale.forEach { id ->
                db.delete("messages", "room_type = 'circle' AND circle_id = ?", arrayOf(id))
                db.delete("hidden_messages", "circle_id = ?", arrayOf(id))
                db.delete("circle_members", "circle_id = ?", arrayOf(id))
                db.delete("circles", "id = ?", arrayOf(id))
            }
            circles.forEach { c ->
                val flags = getCircleFlags(db, c.id)
                val cv = ContentValues().apply {
                    put("id", c.id)
                    put("name", c.name)
                    put("kind", c.kind)
                    put("owner_id", c.ownerId)
                    put("max_members", c.maxMembers)
                    put("member_count", c.memberCount)
                    put("is_pinned", if (flags.first) 1 else 0)
                    put("is_archived", if (flags.second) 1 else 0)
                    put("updated_at", now)
                }
                db.insertWithOnConflict("circles", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
                replaceMembers(db, c.id, c.members)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /** Menghapus seluruh data lokal (dipakai saat logout agar akun berikutnya tidak mewarisi data lama). */
    fun clearAllData() {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("messages", null, null)
            db.delete("hidden_messages", null, null)
            db.delete("circle_members", null, null)
            db.delete("circles", null, null)
            db.delete("directs", null, null)
            db.delete("feed_cache", null, null)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun getCircles(): List<CircleItem> {
        val list = mutableListOf<CircleItem>()
        val db = readableDatabase
        val membersByCircle = loadMembers(db)
        db.rawQuery(
            """
            SELECT id, name, kind, owner_id, max_members, member_count, is_pinned, is_archived
            FROM circles
            ORDER BY is_pinned DESC, updated_at DESC
            """.trimIndent(),
            null
        ).use { cur ->
            while (cur.moveToNext()) {
                val circleId = cur.getString(0)
                list.add(
                    CircleItem(
                        id = circleId,
                        name = cur.getString(1),
                        kind = cur.getString(2),
                        ownerId = cur.getString(3),
                        maxMembers = cur.getInt(4),
                        memberCount = cur.getInt(5),
                        isPinned = cur.getInt(6) == 1,
                        isArchived = cur.getInt(7) == 1,
                        members = membersByCircle[circleId].orEmpty()
                    )
                )
            }
        }
        return list
    }

    // ---------------- Direct chats (chat pribadi, terpisah dari circles) ----

    /**
     * Sinkronkan daftar direct chat dengan server: upsert lalu hapus baris lokal
     * yang tidak lagi ada di server. Peer disimpan per room; bila payload server
     * tidak menyertakan peer, baris lama dipertahankan.
     */
    fun syncDirects(directs: List<CircleItem>) {
        val db = writableDatabase
        val now = System.currentTimeMillis()
        val keepIds = directs.map { it.id }.toSet()
        db.beginTransaction()
        try {
            val stale = mutableListOf<String>()
            db.rawQuery("SELECT DISTINCT room_id FROM directs", null).use { c ->
                while (c.moveToNext()) {
                    val id = c.getString(0)
                    if (id !in keepIds) stale.add(id)
                }
            }
            stale.forEach { id ->
                db.delete("messages", "room_type = 'direct' AND circle_id = ?", arrayOf(id))
                db.delete("hidden_messages", "circle_id = ?", arrayOf(id))
                db.delete("directs", "room_id = ?", arrayOf(id))
            }
            directs.forEach { upsertDirect(db, it, now) }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /** Simpan satu direct chat (dipakai saat memastikan room baru via /api/directs). */
    fun upsertDirectRoom(direct: CircleItem) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            upsertDirect(db, direct, System.currentTimeMillis())
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    private fun upsertDirect(db: SQLiteDatabase, direct: CircleItem, now: Long) {
        // Peer direct: satu-satunya member selain diri sendiri (bila ada).
        val peers = direct.members.filter { it.id.isNotBlank() }
        if (peers.isEmpty()) return // jangan hapus nama peer yang sudah tersimpan
        db.delete("directs", "room_id = ?", arrayOf(direct.id))
        peers.forEach { peer ->
            val cv = ContentValues().apply {
                put("room_id", direct.id)
                put("peer_id", peer.id)
                put("peer_pin", peer.pin)
                put("peer_name", peer.displayName)
                put("peer_presence", peer.presence)
                put("peer_avatar_url", peer.avatarUrl)
                put("peer_last_seen_at", peer.lastSeenAt)
                put("updated_at", now)
            }
            db.insertWithOnConflict("directs", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
        }
    }

    fun deleteDirectLocal(roomId: String) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("messages", "room_type = 'direct' AND circle_id = ?", arrayOf(roomId))
            db.delete("hidden_messages", "circle_id = ?", arrayOf(roomId))
            db.delete("directs", "room_id = ?", arrayOf(roomId))
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /**
     * Seluruh ruang percakapan untuk daftar chat: circle (GRUP) + direct chat
     * (2 orang). Direct dipetakan ke CircleItem(kind="direct") dengan `members`
     * berisi lawan bicara relatif terhadap user yang sedang login.
     */
    fun getRooms(currentUserId: String): List<CircleItem> {
        val groups = getCircles()
        val directs = mutableListOf<CircleItem>()
        readableDatabase.rawQuery(
            """
            SELECT room_id, peer_id, peer_pin, peer_name, peer_presence,
                   peer_avatar_url, peer_last_seen_at, updated_at
            FROM directs
            ORDER BY updated_at DESC
            """.trimIndent(),
            null
        ).use { cur ->
            while (cur.moveToNext()) {
                val roomId = cur.getString(0)
                val peerId = cur.getString(1)
                if (peerId == currentUserId) continue // baris diri sendiri: bukan peer
                val peer = ContactUser(
                    id = peerId,
                    pin = cur.getString(2).orEmpty(),
                    displayName = cur.getString(3).orEmpty(),
                    presence = cur.getString(4) ?: "offline",
                    avatarUrl = cur.getString(5)?.takeIf { it.isNotEmpty() && it != "null" },
                    lastSeenAt = cur.getString(6)?.takeIf { it.isNotEmpty() && it != "null" }
                )
                directs.add(
                    CircleItem(
                        id = roomId,
                        name = peer.displayName.ifBlank { "Chat Pribadi" },
                        kind = "direct",
                        ownerId = "",
                        maxMembers = 2,
                        memberCount = 2,
                        members = listOf(peer)
                    )
                )
            }
        }
        return groups + directs
    }

    fun setCirclePinned(circleId: String, pinned: Boolean) {
        val cv = ContentValues().apply { put("is_pinned", if (pinned) 1 else 0) }
        writableDatabase.update("circles", cv, "id = ?", arrayOf(circleId))
    }

    fun setCircleArchived(circleId: String, archived: Boolean) {
        val cv = ContentValues().apply { put("is_archived", if (archived) 1 else 0) }
        writableDatabase.update("circles", cv, "id = ?", arrayOf(circleId))
    }

    fun deleteCircleLocal(circleId: String) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("messages", "room_type = 'circle' AND circle_id = ?", arrayOf(circleId))
            db.delete("hidden_messages", "circle_id = ?", arrayOf(circleId))
            db.delete("circle_members", "circle_id = ?", arrayOf(circleId))
            db.delete("circles", "id = ?", arrayOf(circleId))
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun deleteMessageLocal(messageId: String) {
        writableDatabase.delete("messages", "id = ?", arrayOf(messageId))
    }

    /**
     * Permanently removes a message for this device and records it as hidden so that
     * any subsequent server re-fetch (polling / WebSocket) can never resurrect it.
     */
    fun hideMessage(messageId: String, circleId: String) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val cv = ContentValues().apply {
                put("message_id", messageId)
                put("circle_id", circleId)
            }
            db.insertWithOnConflict("hidden_messages", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
            db.delete("messages", "id = ?", arrayOf(messageId))
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun upsertMessages(messages: List<MessageItem>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val hidden = mutableSetOf<String>()
            db.rawQuery("SELECT message_id FROM hidden_messages", null).use { c ->
                while (c.moveToNext()) hidden.add(c.getString(0))
            }
            messages.forEach { m ->
                if (m.id in hidden) return@forEach
                val existingLocalPath = getLocalPathForMessage(db, m.id) ?: m.localPath
                // Pertahankan status baca lokal bila server belum menandainya,
                // agar badge "belum dibaca" tidak muncul kembali setelah re-fetch.
                val existingReadAt = m.readAt ?: getReadAtForMessage(db, m.id)
                val existingDeliveredAt = m.deliveredAt ?: getDeliveredAtForMessage(db, m.id)
                val cv = ContentValues().apply {
                    put("id", m.id)
                    put("room_type", m.roomType)
                    put("circle_id", m.circleId)
                    put("sender_id", m.senderId)
                    put("kind", m.kind)
                    put("body", m.body)
                    put("media_url", m.mediaUrl)
                    put("media_key", m.mediaKey)
                    put("mime_type", m.mimeType)
                    put("file_name", m.fileName)
                    put("size_bytes", m.sizeBytes)
                    put("local_path", existingLocalPath)
                    put("delivered_at", existingDeliveredAt)
                    put("read_at", existingReadAt)
                    put("inserted_at", m.insertedAt)
                    put("duration_ms", m.durationMs)
                    put("waveform", m.waveform.takeIf { it.isNotEmpty() }?.joinToString(","))
                    put("iv", m.iv)
                    put("voice_storage_key", m.voiceStorageKey)
                }
                db.insertWithOnConflict("messages", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun getMessages(roomType: String, circleId: String, limit: Int = 50, offset: Int = 0): List<MessageItem> {
        val list = mutableListOf<MessageItem>()
        readableDatabase.rawQuery(
            """
            SELECT id, circle_id, sender_id, kind, body, media_url, media_key, mime_type,
                   file_name, size_bytes, local_path, delivered_at, read_at, inserted_at,
                   duration_ms, waveform, iv, voice_storage_key
            FROM (
                SELECT * FROM messages
                WHERE room_type = ? AND circle_id = ?
                ORDER BY inserted_at DESC LIMIT ? OFFSET ?
            ) ORDER BY inserted_at ASC
            """.trimIndent(),
            arrayOf(roomType, circleId, limit.toString(), offset.toString())
        ).use { cur ->
            while (cur.moveToNext()) {
                list.add(
                    MessageItem(
                        id = cur.getString(0),
                        roomType = roomType,
                        circleId = cur.getString(1),
                        senderId = cur.getString(2),
                        kind = cur.getString(3),
                        body = cur.getString(4),
                        mediaUrl = cur.getString(5),
                        mediaKey = cur.getString(6),
                        mimeType = cur.getString(7),
                        fileName = cur.getString(8),
                        sizeBytes = cur.getLong(9),
                        localPath = cur.getString(10),
                        deliveredAt = cur.getString(11),
                        readAt = cur.getString(12),
                        insertedAt = cur.getString(13),
                        durationMs = cur.getInt(14),
                        waveform = parseWaveform(cur.getString(15)),
                        iv = cur.getString(16),
                        voiceStorageKey = cur.getString(17)
                    )
                )
            }
        }
        return list
    }

    private fun parseWaveform(raw: String?): List<Int> {
        if (raw.isNullOrBlank()) return emptyList()
        return raw.split(",").mapNotNull { it.trim().toIntOrNull() }
    }

    fun updateMessageLocalPath(messageId: String, localPath: String) {
        val cv = ContentValues().apply { put("local_path", localPath) }
        writableDatabase.update("messages", cv, "id = ?", arrayOf(messageId))
    }

    fun upsertFeed(items: List<FeedItem>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            items.forEach { f ->
                val cv = ContentValues().apply {
                    put("id", f.id)
                    put("author_id", f.authorId)
                    put("author_pin", f.authorPin)
                    put("author_display_name", f.authorDisplayName)
                    put("author_avatar_url", f.authorAvatarUrl)
                    put("content", f.content)
                    put("media_url", f.mediaUrl)
                    put("published_at", f.publishedAt)
                    put("likes_count", f.likesCount)
                    put("liked_by_me", if (f.likedByMe) 1 else 0)
                }
                db.insertWithOnConflict("feed_cache", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun getFeed(): List<FeedItem> {
        val list = mutableListOf<FeedItem>()
        readableDatabase.rawQuery(
            """
            SELECT id, author_id, author_pin, author_display_name, author_avatar_url,
                   content, media_url, published_at, likes_count, liked_by_me
            FROM feed_cache ORDER BY published_at DESC
            """.trimIndent(),
            null
        ).use { cur ->
            while (cur.moveToNext()) {
                list.add(
                    FeedItem(
                        id = cur.getString(0),
                        authorId = cur.getString(1),
                        authorPin = cur.getString(2),
                        authorDisplayName = cur.getString(3),
                        authorAvatarUrl = cur.getString(4),
                        content = cur.getString(5),
                        mediaUrl = cur.getString(6),
                        publishedAt = cur.getString(7),
                        likesCount = cur.getInt(8),
                        likedByMe = cur.getInt(9) == 1
                    )
                )
            }
        }
        return list
    }

    fun cacheFileFromUri(uri: Uri, targetFileName: String): Triple<File, String, String> {
        val cr = context.contentResolver
        val mimeType = cr.getType(uri) ?: "application/octet-stream"
        val resolvedName = queryDisplayName(uri) ?: targetFileName
        val safeName = "${System.currentTimeMillis()}_${resolvedName.replace(Regex("[^A-Za-z0-9._-]"), "_")}"
        val outFile = File(mediaCacheDir, safeName)
        val rawBytes = cr.openInputStream(uri)?.use { it.readBytes() } ?: error("Cannot read selected file")
        outFile.writeBytes(rawBytes)
        return Triple(outFile, resolvedName, mimeType)
    }

    fun cachedFileForKey(mediaKey: String, fileName: String?): File {
        val safeKey = mediaKey.replace("/", "_")
        val ext = fileName?.substringAfterLast('.', "")?.takeIf { it.isNotEmpty() }?.let { ".$it" } ?: ""
        val name = if (safeKey.endsWith(ext)) safeKey else "$safeKey$ext"
        return File(mediaCacheDir, name)
    }

    fun cachedFileForAvatar(avatarUrl: String): File {
        val safeKey = avatarUrl.replace(Regex("[^A-Za-z0-9._-]"), "_")
        return File(mediaCacheDir, "avatar_$safeKey")
    }

    private fun queryDisplayName(uri: Uri): String? {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) return c.getString(0)
        }
        return null
    }

    /**
     * Timpa snapshot anggota circle. Bila [members] kosong (endpoint server tidak
     * menyertakan detail anggota), baris lama dipertahankan supaya nama peer untuk
     * chat direct tidak hilang dari cache lokal.
     */
    private fun replaceMembers(db: SQLiteDatabase, circleId: String, members: List<ContactUser>) {
        if (members.isEmpty()) return
        db.delete("circle_members", "circle_id = ?", arrayOf(circleId))
        members.filter { it.id.isNotBlank() }.forEach { m ->
            val cv = ContentValues().apply {
                put("circle_id", circleId)
                put("user_id", m.id)
                put("pin", m.pin)
                put("display_name", m.displayName)
                put("presence", m.presence)
                put("avatar_url", m.avatarUrl)
                put("last_seen_at", m.lastSeenAt)
            }
            db.insertWithOnConflict("circle_members", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
        }
    }

    private fun loadMembers(db: SQLiteDatabase): Map<String, List<ContactUser>> {
        val result = mutableMapOf<String, MutableList<ContactUser>>()
        db.rawQuery(
            """
            SELECT circle_id, user_id, pin, display_name, presence, avatar_url, last_seen_at
            FROM circle_members
            """.trimIndent(),
            null
        ).use { cur ->
            while (cur.moveToNext()) {
                val circleId = cur.getString(0)
                val member = ContactUser(
                    id = cur.getString(1),
                    pin = cur.getString(2).orEmpty(),
                    displayName = cur.getString(3).orEmpty(),
                    presence = cur.getString(4) ?: "offline",
                    avatarUrl = cur.getString(5)?.takeIf { it.isNotEmpty() && it != "null" },
                    lastSeenAt = cur.getString(6)?.takeIf { it.isNotEmpty() && it != "null" }
                )
                result.getOrPut(circleId) { mutableListOf() }.add(member)
            }
        }
        return result
    }

    private fun getCircleFlags(db: SQLiteDatabase, circleId: String): Pair<Boolean, Boolean> {
        db.rawQuery("SELECT is_pinned, is_archived FROM circles WHERE id = ?", arrayOf(circleId)).use { c ->
            if (c.moveToFirst()) return (c.getInt(0) == 1) to (c.getInt(1) == 1)
        }
        return false to false
    }

    private fun getLocalPathForMessage(db: SQLiteDatabase, messageId: String): String? {
        db.rawQuery("SELECT local_path FROM messages WHERE id = ?", arrayOf(messageId)).use { c ->
            if (c.moveToFirst()) return c.getString(0)
        }
        return null
    }

    private fun getReadAtForMessage(db: SQLiteDatabase, messageId: String): String? {
        db.rawQuery("SELECT read_at FROM messages WHERE id = ?", arrayOf(messageId)).use { c ->
            if (c.moveToFirst()) return c.getString(0)
        }
        return null
    }

    private fun getDeliveredAtForMessage(db: SQLiteDatabase, messageId: String): String? {
        db.rawQuery("SELECT delivered_at FROM messages WHERE id = ?", arrayOf(messageId)).use { c ->
            if (c.moveToFirst()) return c.getString(0)
        }
        return null
    }

    fun updateMessageAcknowledgement(messageId: String, deliveredAt: String?, readAt: String?) {
        val values = ContentValues()
        deliveredAt?.let { values.put("delivered_at", it) }
        readAt?.let { values.put("read_at", it) }
        if (values.size() > 0) {
            writableDatabase.update("messages", values, "id = ?", arrayOf(messageId))
        }
    }

    /**
     * Menandai pesan masuk pada sebuah circle sebagai sudah dibaca (lokal saja).
     * Dipakai agar badge "belum dibaca" tetap akurat walau laporan dibaca (read receipt)
     * dimatikan oleh pengguna.
     */
    fun markIncomingMessagesReadLocal(roomType: String, circleId: String, currentUserId: String) {
        val cv = ContentValues().apply { put("read_at", java.time.Instant.now().toString()) }
        writableDatabase.update(
            "messages",
            cv,
            "room_type = ? AND circle_id = ? AND sender_id != ? AND read_at IS NULL",
            arrayOf(roomType, circleId, currentUserId)
        )
    }
}
