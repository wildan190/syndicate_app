package com.jetamp.syndicate_app.data

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.provider.Settings
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.util.concurrent.TimeUnit

/** Cari circle direct yang sudah dikenal untuk [peerId] tanpa memanggil jaringan. */
internal fun SyndicApiClient.findCachedDirectCircle(peerId: String): CircleItem? {
    if (pendingDirectCircleDeletes.containsKey(peerId)) return null
    return directCircleCache[peerId]
}

internal suspend fun SyndicApiClient.listCircles(): Result<List<CircleItem>> = withContext(Dispatchers.IO) {
    runCatching {
        val respJson = getJson("/api/circles")
        val arr = respJson.getJSONArray("circles")
        val list = List(arr.length()) { i ->
            val c = arr.getJSONObject(i)
            val membersArr = c.optJSONArray("members")
            val membersList = if (membersArr != null) {
                List(membersArr.length()) { j ->
                    val mObj = membersArr.getJSONObject(j)
                    val uObj = mObj.optJSONObject("user")
                    if (uObj != null) {
                        ContactUser(
                            id = uObj.getString("id"),
                            pin = uObj.getString("pin"),
                            displayName = uObj.getString("display_name"),
                            presence = uObj.optString("presence", "offline"),
                            avatarUrl = uObj.optString("avatar_url").takeIf { it.isNotEmpty() && it != "null" },
                            lastSeenAt = uObj.optString("last_seen_at").takeIf { it.isNotEmpty() && it != "null" }
                        )
                    } else {
                        ContactUser(id = mObj.getString("user_id"), pin = "", displayName = "", presence = "offline")
                    }
                }
            } else emptyList()

            CircleItem(
                id = c.getString("id"),
                name = c.getString("name"),
                kind = c.getString("kind"),
                ownerId = c.getString("owner_id"),
                maxMembers = c.optInt("max_members", 30),
                memberCount = c.optInt("member_count", 1),
                members = membersList
            )
        }
        synchronized(circleDataLock) {
            val activeCircles = list.filterNot { isCircleDeleted(it.id) }
            localStore.syncCircles(activeCircles)
            rememberDirectCircles(activeCircles)
            activeCircles
        }
    }
}

internal suspend fun SyndicApiClient.createCircle(name: String, kind: String = "group"): Result<CircleItem> =
    withContext(Dispatchers.IO) {
        runCatching {
            val payload = JSONObject().apply {
                put("name", name)
                put("kind", kind)
            }
            val respJson = postJson("/api/circles", payload, authenticated = true)
            val c = respJson.getJSONObject("circle")
            CircleItem(
                id = c.getString("id"),
                name = c.getString("name"),
                kind = c.getString("kind"),
                ownerId = c.getString("owner_id"),
                maxMembers = c.optInt("max_members", 30),
                memberCount = 1
            )
        }
    }

internal suspend fun SyndicApiClient.ensureDirectCircle(targetUserId: String): Result<CircleItem> =
    withContext(Dispatchers.IO) {
        runCatching {
            pendingDirectCircleDeletes[targetUserId]?.await()
            val payload = JSONObject().apply { put("target_user_id", targetUserId) }
            val respJson = postJson("/api/circles/direct", payload, authenticated = true)
            val c = respJson.getJSONObject("circle")
            val item = CircleItem(
                id = c.getString("id"),
                name = c.getString("name"),
                kind = c.getString("kind"),
                ownerId = c.getString("owner_id"),
                maxMembers = c.optInt("max_members", 2),
                memberCount = c.optInt("member_count", 2)
            )
            localStore.upsertCircles(listOf(item))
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
    pendingPeerDeletes: Map<String, CompletableDeferred<Unit>> = emptyMap()
): Result<Unit> =
    withContext(Dispatchers.IO) {
        val result = try {
            runCatching {
                val req = Request.Builder().url("$baseUrl/api/circles/$circleId").delete().build()
                val builder = req.newBuilder()
                applyAuth(builder, true)
                http.newCall(builder.build()).execute().use { resp ->
                    if (!resp.isSuccessful && resp.code != 404) {
                        error("HTTP ${resp.code}: ${resp.message}")
                    }
                }
                synchronized(circleDataLock) {
                    localStore.deleteCircleLocal(circleId)
                    forgetDirectCircle(circleId)
                }
                Unit
            }
        } finally {
            completeDirectCircleDeletion(pendingPeerDeletes)
        }
        if (result.isFailure) restoreCircleAfterDeleteFailure(circleId)
        result
    }
