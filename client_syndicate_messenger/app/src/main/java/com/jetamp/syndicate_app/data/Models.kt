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
    val recipient: ContactUser,
    val blockedById: String? = null
)

/**
 * Baris ruang percakapan untuk daftar chat.
 * `kind == "group"` -> CIRCLE (chat grup, maks 30 anggota, punya members).
 * `kind == "direct"` -> chat pribadi 2 orang (server: /api/directs), `members`
 * berisi tepat satu entri: lawan bicara.
 */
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

internal fun resolveDirectPeerUser(
    circle: CircleItem,
    currentUserId: String,
    contacts: List<ContactItem>,
    messages: List<MessageItem>
): ContactUser? {
    if (circle.kind != "direct" && circle.memberCount > 2) return null

    fun ContactUser.asPeerOrNull() =
        takeIf { id != currentUserId && displayName.isNotBlank() }

    fun ContactItem.peerForCurrentUser(): ContactUser? = when (currentUserId) {
        requester.id -> recipient
        recipient.id -> requester
        else -> null
    }

    val incomingSenderId = messages.lastOrNull {
        it.senderId.isNotBlank() && it.senderId != currentUserId
    }?.senderId
    if (incomingSenderId != null) {
        circle.members.firstOrNull { it.id == incomingSenderId }
            ?.asPeerOrNull()
            ?.let { return it }
        contacts.firstNotNullOfOrNull { contact ->
            contact.peerForCurrentUser()
                ?.takeIf { it.id == incomingSenderId }
                ?.asPeerOrNull()
        }?.let { return it }
    }

    circle.members.firstOrNull { it.id != currentUserId }
        ?.asPeerOrNull()
        ?.let { return it }

    val contactPeer = contacts.firstNotNullOfOrNull { contact ->
        val peer = contact.peerForCurrentUser()?.asPeerOrNull() ?: return@firstNotNullOfOrNull null
        peer.takeIf {
            circle.name.equals(peer.displayName, ignoreCase = true) ||
                (peer.pin.isNotBlank() && circle.name.contains(peer.pin, ignoreCase = true))
        }
    }
    if (contactPeer != null) return contactPeer

    // Fallback terakhir khusus chat direct: nama circle di server mengikuti nama
    // TARGET siapa pun yang membuat circle, sehingga di sisi pembuat lawan bicara
    // nama itu justru nama sendiri (mis. "Johan Cruyff"). Bila member snapshot
    // belum tersedia dan user hanya punya SATU kontak accepted, chat direct itu
    // pasti percakapan dengan kontak tersebut.
    val isDirectCircle = circle.kind == "direct" || circle.memberCount <= 2
    if (isDirectCircle) {
        val candidates = contacts.mapNotNull { it.peerForCurrentUser()?.asPeerOrNull() }.distinctBy { it.id }
        if (candidates.size == 1) return candidates.first()
    }

    return null
}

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
    /** Jenis ruang: "circle" (grup) atau "direct" (chat 2 orang). */
    val roomType: String = "circle",
    /** ID ruang tempat pesan menempel (circles.id untuk grup, direct_chats.id untuk direct). */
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
    val voiceStorageKey: String? = null,
    val localPaths: List<String> = emptyList()
)

/** Format durasi mm:ss untuk label voice note. */
fun formatVoiceDuration(durationMs: Int): String {
    val totalSeconds = (durationMs.coerceAtLeast(0)) / 1000
    return "%d:%02d".format(totalSeconds / 60, totalSeconds % 60)
}

/**
 * Update profil peer yang datang realtime dari server (event `profile_updated`
 * / `presence_updated` di topik pribadi `user:<id>`). Nilai null berarti server
 * menyembunyikan field tersebut karena setelan privacy pemiliknya.
 */
@Immutable
data class PeerProfileUpdate(
    val userId: String,
    val displayName: String? = null,
    val avatarUrl: String? = null,
    val presence: String? = null,
    val lastSeenAt: String? = null
)

/** Penanda id ruang "draft": circle belum dibuat di server sampai pesan pertama dikirim. */
const val DRAFT_CIRCLE_PREFIX = "draft:"

/**
 * Circle sementara untuk chat pribadi yang belum dibuat di server (ruang "draft").
 * Chat 2 orang TIDAK lagi dibuat sebagai circle di server — saat pesan pertama
 * dikirim, klien memanggil POST /api/directs untuk membentuk direct chat asli.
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

@Immutable
data class StoryUser(
    val id: String,
    val pin: String,
    val displayName: String,
    val avatarUrl: String?
)

@Immutable
data class StoryItem(
    val id: String,
    val content: String,
    val mediaUrl: String?,
    val mediaType: String?,
    val publishedAt: String,
    val expiresAt: String,
    val viewedByMe: Boolean,
    val viewsCount: Int
)

@Immutable
data class StoryGroup(
    val author: StoryUser,
    val stories: List<StoryItem>,
    val unseenCount: Int,
    val latestAt: String,
    val isMe: Boolean
)

data class PendingOperation(
    val id: String,
    val type: String,
    val payload: String,
    val createdAt: Long,
    val attempts: Int
)
