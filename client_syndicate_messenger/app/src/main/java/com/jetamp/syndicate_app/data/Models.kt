package com.jetamp.syndicate_app.data

import androidx.compose.runtime.Immutable

@Immutable
data class UserProfile(
    val id: String,
    val email: String,
    val pin: String,
    val displayName: String,
    val bioStatus: String,
    val avatarUrl: String?,
    val presence: String,
    val lastSeenAt: String? = null,
    val readReceiptsEnabled: Boolean = true,
    val bioPrivacy: String = "everyone",
    val presencePrivacy: String = "everyone",
    val lastSeenPrivacy: String = "everyone",
    /** Pengecualian per-kontak untuk mode "kontak kecuali", key = bio/presence/last_seen. */
    val privacyExceptions: Map<String, List<String>> = emptyMap()
)

@Immutable
data class ContactUser(
    val id: String,
    val pin: String,
    val displayName: String,
    val presence: String,
    val avatarUrl: String? = null,
    val lastSeenAt: String? = null
)

@Immutable
data class ContactItem(
    val id: String,
    val status: String,
    val acceptedAt: String?,
    val requester: ContactUser,
    val recipient: ContactUser
)

@Immutable
data class CircleItem(
    val id: String,
    val name: String,
    val kind: String,
    val ownerId: String,
    val maxMembers: Int,
    val memberCount: Int,
    val isPinned: Boolean = false,
    val isArchived: Boolean = false,
    val members: List<ContactUser> = emptyList()
)

@Immutable
data class UploadedMedia(
    val mediaKey: String,
    val mediaUrl: String,
    val fileName: String,
    val mimeType: String,
    val sizeBytes: Long
)

/** Slot unggah voice note yang ditandatangani server (presigned PUT ke object storage). */
@Immutable
data class VoiceUploadSlot(
    val storageKey: String,
    val uploadUrl: String
)

@Immutable
data class MessageItem(
    val id: String,
    val circleId: String,
    val senderId: String,
    val kind: String,
    val body: String,
    val mediaUrl: String? = null,
    /** Untuk voice note: nilai ini adalah kunci AES-256 (Base64), bukan object key. */
    val mediaKey: String? = null,
    val mimeType: String? = null,
    val fileName: String? = null,
    val sizeBytes: Long = 0L,
    val localPath: String? = null,
    val deliveredAt: String? = null,
    val readAt: String? = null,
    val insertedAt: String,
    // ---- Voice note (kind == "voice") ----
    /** Durasi audio dalam milidetik. */
    val durationMs: Int = 0,
    /** Sampel amplitudo 0..100 (30..50 titik) untuk merender waveform. */
    val waveform: List<Int> = emptyList(),
    /** IV/nonce AES-GCM (Base64, 12 byte) untuk dekripsi voice note. */
    val iv: String? = null,
    /** Object key blob terenkripsi di object storage. */
    val voiceStorageKey: String? = null
)

/** Format durasi mm:ss untuk label voice note. */
fun formatVoiceDuration(durationMs: Int): String {
    val totalSeconds = (durationMs.coerceAtLeast(0)) / 1000
    return "%d:%02d".format(totalSeconds / 60, totalSeconds % 60)
}

/** Penanda id ruang "draft": circle belum dibuat di server sampai pesan pertama dikirim. */
const val DRAFT_CIRCLE_PREFIX = "draft:"

/**
 * Circle sementara untuk chat pribadi yang belum punya pesan. Dipakai agar membuka
 * kontak / "Chat Baru" langsung menampilkan ruang chat TANPA membuat chat kosong di
 * daftar. Circle asli baru dibuat saat pesan pertama benar-benar dikirim.
 */
fun draftDirectCircle(peer: ContactUser): CircleItem = CircleItem(
    id = "$DRAFT_CIRCLE_PREFIX${peer.id}",
    name = peer.displayName,
    kind = "direct",
    ownerId = "",
    maxMembers = 2,
    memberCount = 2,
    members = listOf(peer)
)

/** True bila [CircleItem] ini masih berupa draft (belum ada di server). */
fun CircleItem.isDraftCircle(): Boolean = id.startsWith(DRAFT_CIRCLE_PREFIX)

/** peerId yang terenkripsi di dalam id draft, atau null bila bukan draft. */
fun CircleItem.draftPeerId(): String? =
    if (isDraftCircle()) id.removePrefix(DRAFT_CIRCLE_PREFIX) else null

@Immutable
data class LikeResult(
    val liked: Boolean,
    val likesCount: Int
)

@Immutable
data class FeedItem(
    val id: String,
    val authorId: String,
    val authorPin: String,
    val authorDisplayName: String,
    val authorAvatarUrl: String? = null,
    val content: String,
    val mediaUrl: String?,
    val publishedAt: String,
    val likesCount: Int = 0,
    val likedByMe: Boolean = false
)
