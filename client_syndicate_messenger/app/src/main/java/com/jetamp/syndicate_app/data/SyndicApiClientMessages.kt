package com.jetamp.syndicate_app.data

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.provider.Settings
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

internal suspend fun SyndicApiClient.listMessages(circleId: String): Result<List<MessageItem>> =
    withContext(Dispatchers.IO) {
        runCatching {
            val respJson = getJson("/api/circles/$circleId/messages")
            val arr = respJson.getJSONArray("messages")
            val remote = List(arr.length()) { i ->
                val m = arr.getJSONObject(i)
                val meta = m.optJSONObject("metadata")
                MessageItem(
                    id = m.getString("id"),
                    circleId = m.getString("circle_id"),
                    senderId = m.getString("sender_id"),
                    kind = m.getString("kind"),
                    body = m.optString("body", ""),
                    mediaUrl = meta?.optString("media_url")?.takeIf { it.isNotEmpty() },
                    mediaKey = meta?.optString("media_key")?.takeIf { it.isNotEmpty() },
                    mimeType = meta?.optString("mime_type")?.takeIf { it.isNotEmpty() },
                    fileName = meta?.optString("file_name")?.takeIf { it.isNotEmpty() },
                    sizeBytes = meta?.optLong("size_bytes", 0L) ?: 0L,
                    deliveredAt = m.optString("delivered_at").takeIf { it.isNotEmpty() && it != "null" },
                    readAt = m.optString("read_at").takeIf { it.isNotEmpty() && it != "null" },
                    insertedAt = m.optString("inserted_at", ""),
                    durationMs = meta?.optInt("duration_ms", 0) ?: 0,
                    waveform = parseWaveform(meta?.optJSONArray("waveform")),
                    iv = meta?.optString("iv")?.takeIf { it.isNotEmpty() && it != "null" },
                    voiceStorageKey = meta?.optString("storage_key")?.takeIf { it.isNotEmpty() && it != "null" }
                )
            }
            synchronized(circleDataLock) {
                if (isCircleDeleted(circleId)) {
                    emptyList()
                } else {
                    localStore.upsertMessages(remote)
                    localStore.getMessages(circleId)
                }
            }
        }
    }

internal suspend fun SyndicApiClient.sendMessage(circleId: String, body: String): Result<Unit> =
    withContext(Dispatchers.IO) {
        runCatching {
            val payload = JSONObject().apply {
                put("kind", "text")
                put("body", body)
            }
            postJson("/api/circles/$circleId/messages", payload, authenticated = true)
            Unit
        }
    }

internal suspend fun SyndicApiClient.sendPing(circleId: String): Result<Unit> = withContext(Dispatchers.IO) {
    runCatching {
        postJson("/api/circles/$circleId/ping", JSONObject(), authenticated = true)
        Unit
    }
}

internal suspend fun SyndicApiClient.ackMessage(messageId: String, ackType: String = "read"): Result<Unit> =
    withContext(Dispatchers.IO) {
        runCatching {
            val payload = JSONObject().apply { put("ack_type", ackType) }
            postJson("/api/messages/$messageId/ack", payload, authenticated = true)
            Unit
        }
    }

internal suspend fun SyndicApiClient.deleteMessage(messageId: String): Result<Unit> =
    withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder().url("$baseUrl/api/messages/$messageId").delete().build()
            val builder = req.newBuilder()
            applyAuth(builder, true)
            http.newCall(builder.build()).execute().use { resp ->
                if (!resp.isSuccessful && resp.code != 404) {
                    error("HTTP ${resp.code}: ${resp.message}")
                }
            }
            localStore.deleteMessageLocal(messageId)
            Unit
        }
    }
