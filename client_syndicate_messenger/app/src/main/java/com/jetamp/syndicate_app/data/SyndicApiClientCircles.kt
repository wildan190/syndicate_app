package com.jetamp.syndicate_app.data

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject

/** Cari circle direct yang sudah dikenal untuk [peerId] tanpa memanggil jaringan. */
internal fun SyndicApiClient.findCachedDirectCircle(peerId: String): CircleItem? {
    if (pendingDirectCircleDeletes.containsKey(peerId)) return null
    return directCircleCache[peerId]
}

/** Prefiks path REST untuk jenis ruang: grup -> /circles, direct -> /directs. */
internal fun roomPathPrefix(roomType: String): String =
    if (roomType.equals("direct", ignoreCase = true)) "/api/directs" else "/api/circles"

internal fun CircleItem.roomType(): String =
    if (kind.equals("direct", ignoreCase = true)) "direct" else "circle"

/** Parse objek user (payload public_user) menjadi [ContactUser]. */
internal fun parseContactUser(uObj: JSONObject): ContactUser = ContactUser(
    id = uObj.getString("id"),
    pin = uObj.optString("pin", ""),
    displayName = uObj.optString("display_name", ""),
    presence = uObj.optString("presence", "offline").takeIf { it.isNotEmpty() && it != "null" } ?: "offline",
    avatarUrl = uObj.optString("avatar_url").takeIf { it.isNotEmpty() && it != "null" },
    lastSeenAt = uObj.optString("last_seen_at").takeIf { it.isNotEmpty() && it != "null" }
)

/**
 * Muat seluruh ruang percakapan: circle (CHAT GRUP) + direct chat (chat pribadi
 * 2 orang, endpoint /api/directs). Domain dipisah di server; klien menyatukannya
 * hanya sebagai baris daftar chat, dengan kind "group" vs "direct".
 */
internal suspend fun SyndicApiClient.listCircles(): Result<List<CircleItem>> =
    withContext(Dispatchers.IO) {
        runCatching {
            val snapshotStartedAt = System.currentTimeMillis()
            val groups = fetchCircleGroups()
            val directs = fetchDirectChats()
            synchronized(circleDataLock) {
                localStore.syncCircles(groups)
                localStore.syncDirects(directs, snapshotStartedAt)
                val pendingDeletes = localStore.pendingCircleDeleteIds()
                val activeGroups = groups.filterNot { isCircleDeleted(it.id) || it.id in pendingDeletes }
                val activeDirects = directs.filterNot { isCircleDeleted(it.id) || localStore.isDirectHidden(it.id) }
                rememberDirectCircles(activeDirects)
                activeDirects + activeGroups
            }
        }
    }

private suspend fun SyndicApiClient.fetchCircleGroups(): List<CircleItem> =
    withContext(Dispatchers.IO) {
        val respJson = getJson("/api/circles")
        val arr = respJson.getJSONArray("circles")
        List(arr.length()) { i ->
            val c = arr.getJSONObject(i)
            val membersArr = c.optJSONArray("members")
            val membersList = if (membersArr != null) {
                List(membersArr.length()) { j ->
                    val mObj = membersArr.getJSONObject(j)
                    val uObj = mObj.optJSONObject("user")
                    if (uObj != null) {
                        parseContactUser(uObj)
                    } else {
                        ContactUser(id = mObj.getString("user_id"), pin = "", displayName = "", presence = "offline")
                    }
                }
            } else emptyList()

            CircleItem(
                id = c.getString("id"),
                name = c.getString("name"),
                kind = c.optString("kind", "group").ifEmpty { "group" },
                ownerId = c.getString("owner_id"),
                maxMembers = c.optInt("max_members", 30),
                memberCount = c.optInt("member_count", 1),
                members = membersList
            )
        }
    }

private suspend fun SyndicApiClient.fetchDirectChats(): List<CircleItem> =
    withContext(Dispatchers.IO) {
        val respJson = getJson("/api/directs")
        val arr = respJson.optJSONArray("directs") ?: org.json.JSONArray()
        List(arr.length()) { i ->
            val d = arr.getJSONObject(i)
            val peerObj = d.optJSONObject("peer")
            val peer = if (peerObj != null) parseContactUser(peerObj) else null
            CircleItem(
                id = d.getString("id"),
                name = peer?.displayName?.takeIf { it.isNotBlank() } ?: "Chat Pribadi",
                kind = "direct",
                ownerId = "",
                maxMembers = 2,
                memberCount = 2,
                members = listOfNotNull(peer)
            )
        }
    }

internal suspend fun SyndicApiClient.createCircle(name: String, kind: String = "group"): Result<CircleItem> =
    withContext(Dispatchers.IO) {
        runCatching {
            // Circle memang hanya grup; direct chat dibuat lewat ensureDirectCircle.
            val payload = JSONObject().apply {
                put("name", name)
                put("kind", "group")
            }
            val respJson = postJson("/api/circles", payload, authenticated = true)
            val c = respJson.getJSONObject("circle")
            CircleItem(
                id = c.getString("id"),
                name = c.getString("name"),
                kind = c.optString("kind", "group"),
                ownerId = c.getString("owner_id"),
                maxMembers = c.optInt("max_members", 30),
                memberCount = c.optInt("member_count", 1)
            )
        }
    }

/**
 * Pastikan chat pribadi dengan [targetUserId] ada di server (POST /api/directs,
 * idempoten) lalu simpan identitas peer ke cache lokal. Tidak lagi membuat
 * circle: domain chat 2 orang sudah terpisah dari circles.
 */
internal suspend fun SyndicApiClient.ensureDirectCircle(
    targetUserId: String,
    fallbackPeer: ContactUser? = null
): Result<CircleItem> =
    withContext(Dispatchers.IO) {
        runCatching {
            pendingDirectCircleDeletes[targetUserId]?.await()
            val payload = JSONObject().apply { put("target_user_id", targetUserId) }
            val respJson = postJson("/api/directs", payload, authenticated = true)
            val d = respJson.getJSONObject("direct")
            val peerObj = d.optJSONObject("peer")
            val cachedPeer = localStore.getCachedContacts()
                .asSequence()
                .mapNotNull { contact ->
                    when (targetUserId) {
                        contact.requester.id -> contact.requester
                        contact.recipient.id -> contact.recipient
                        else -> null
                    }
                }
                .firstOrNull()
            val peer = if (peerObj != null) parseContactUser(peerObj) else fallbackPeer ?: cachedPeer
            val item = CircleItem(
                id = d.getString("id"),
                name = peer?.displayName?.takeIf { it.isNotBlank() } ?: "Chat Pribadi",
                kind = "direct",
                ownerId = "",
                maxMembers = 2,
                memberCount = 2,
                members = listOfNotNull(peer)
            )
            localStore.upsertDirectRoom(item)
            localStore.unhideDirectLocal(item.id)
            restoreCircleAfterDeleteFailure(item.id)
            directCircleCache[targetUserId] = item
            item
        }
    }

internal suspend fun SyndicApiClient.addCircleMember(circleId: String, userId: String): Result<Unit> =
    withContext(Dispatchers.IO) {
        runCatching {
            val payload = JSONObject().apply { put("user_id", userId) }
            postJson("/api/circles/$circleId/members", payload, authenticated = true)
            Unit
        }
    }

internal suspend fun SyndicApiClient.deleteCircle(
    circleId: String,
    pendingPeerDeletes: Map<String, CompletableDeferred<Unit>> = emptyMap(),
    roomType: String = "circle"
): Result<Unit> =
    withContext(Dispatchers.IO) {
        val result = try {
            runCatching {
                if (roomType.equals("direct", ignoreCase = true)) {
                    // A direct chat is shared by both participants. Removing it
                    // from this device must not DELETE the shared server entity.
                    localStore.hideDirectLocal(circleId)
                    forgetDirectCircle(circleId)
                    return@runCatching Unit
                }
                val deleteOpId = localStore.enqueueOperation(
                    "circle_delete",
                    JSONObject().put("circle_id", circleId),
                    "circle_delete_$circleId"
                )
                val path = "${roomPathPrefix(roomType)}/$circleId"
                val req = Request.Builder().url("$baseUrl$path").delete().build()
                val builder = req.newBuilder()
                applyAuth(builder, true)
                localStore.deleteCircleLocal(circleId)
                forgetDirectCircle(circleId)
                http.newCall(builder.build()).execute().use { resp ->
                    if (!resp.isSuccessful && resp.code != 404) {
                        error("HTTP ${resp.code}: ${resp.message}")
                    }
                }
                localStore.completeOperation(deleteOpId)
                synchronized(circleDataLock) {
                    forgetDirectCircle(circleId)
                }
                Unit
            }
        } finally {
            completeDirectCircleDeletion(pendingPeerDeletes)
        }
        if (result.isFailure && !roomType.equals("direct", ignoreCase = true)) {
            // Keep the tombstone and queued delete: local deletion is immediate,
            // the outbox retries the server mutation when connectivity is back.
            Unit
        }
        result
    }
