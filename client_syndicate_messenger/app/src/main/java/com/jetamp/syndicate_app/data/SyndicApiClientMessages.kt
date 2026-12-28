package com.jetamp.syndicate_app.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject

internal suspend fun SyndicApiClient.listMessages(
    roomType: String,
    circleId: String
): Result<List<MessageItem>> =
    withContext(Dispatchers.IO) {
        runCatching {
            val path = "${roomPathPrefix(roomType)}/$circleId/messages"
            val respJson = getJson(path)
            val arr = respJson.getJSONArray("messages")
            val remote = List(arr.length()) { i ->
                val m = arr.getJSONObject(i)
                val meta = m.optJSONObject("metadata")
                MessageItem(
                    id = m.getString("id"),
                    roomType = m.optString("room_type", roomType).ifEmpty { roomType },
                    circleId = m.optString("room_id", m.optString("circle_id", circleId)).ifEmpty { circleId },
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
                if (isRoomDeleted(roomType, circleId)) {
                    emptyList()
                } else {
                    // Read reset cutoff while holding the same lock as local delete.
                    // Otherwise a slow GET started before delete could repopulate
                    // the just-cleared room after a quick reopen.
                    val visibleRemote = if (roomType == "direct") {
                        localStore.messagesAfterDirectReset(circleId, remote)
                    } else remote
                    localStore.upsertMessages(visibleRemote)
                    localStore.getMessages(roomType, circleId)
                }
            }
        }
    }

internal suspend fun SyndicApiClient.sendMessage(
    roomType: String,
    circleId: String,
    body: String
): Result<MessageItem> =
    withContext(Dispatchers.IO) {
        runCatching {
            val payload = JSONObject().apply {
                put("kind", "text")
                put("body", body)
            }
            val response = postJson("${roomPathPrefix(roomType)}/$circleId/messages", payload, authenticated = true)
            val message = response.getJSONObject("message")
            MessageItem(
                id = message.getString("id"),
                roomType = message.optString("room_type", roomType).ifEmpty { roomType },
                circleId = message.optString("room_id", message.optString("circle_id", circleId)).ifEmpty { circleId },
                senderId = message.getString("sender_id"),
                kind = message.optString("kind", "text").ifEmpty { "text" },
                body = message.optString("body", body),
                deliveredAt = message.optString("delivered_at").takeIf { it.isNotBlank() && it != "null" },
                readAt = message.optString("read_at").takeIf { it.isNotBlank() && it != "null" },
                insertedAt = message.optString("inserted_at", java.time.Instant.now().toString())
            )
        }
    }

internal suspend fun SyndicApiClient.sendPing(roomType: String, circleId: String): Result<Unit> =
    withContext(Dispatchers.IO) {
        runCatching {
            postJson("${roomPathPrefix(roomType)}/$circleId/ping", JSONObject(), authenticated = true)
            Unit
        }
    }

internal suspend fun SyndicApiClient.ackMessage(messageId: String, ackType: String = "read"): Result<Unit> =
    withContext(Dispatchers.IO) {
        runCatching {
            suspend fun sendAck(type: String) {
                val payload = JSONObject().apply { put("ack_type", type) }
                val response = postJson("/api/messages/$messageId/ack", payload, authenticated = true)
                val message = response.optJSONObject("message")
                localStore.updateMessageAcknowledgement(
                    messageId,
                    message?.optString("delivered_at")?.takeUnless { it.isBlank() || it == "null" },
                    message?.optString("read_at")?.takeUnless { it.isBlank() || it == "null" }
                )
            }
            if (ackType == "read") {
                // Delivery must be observed before read. Keeping the two server
                // ACKs separate lets senders see gray double-checks before blue.
                sendAck("delivered")
                delay(250)
            }
            sendAck(ackType)
            Unit
        }
    }

internal suspend fun SyndicApiClient.deleteMessage(messageId: String): Result<Unit> =
    withContext(Dispatchers.IO) {
        runCatching {
            localStore.enqueueOperation(
                "message_delete",
                JSONObject().put("message_id", messageId),
                "message_delete_$messageId"
            )
            Unit
        }
    }
