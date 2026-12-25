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

internal fun SyndicApiClient.connectCircleWebSocket(
    circleId: String,
    currentUserId: String,
    onNewMessage: () -> Unit,
    onMessageDeleted: (String) -> Unit,
    onTypingStatusChanged: (userId: String, isTyping: Boolean) -> Unit,
    onPresenceUpdated: (userId: String, presence: String) -> Unit
): SyndicWebSocketManager? {
    val t = token ?: return null
    return SyndicWebSocketManager(
        client = http,
        baseUrl = baseUrl,
        token = t,
        deviceId = deviceId,
        circleId = circleId,
        currentUserId = currentUserId,
        onNewMessage = onNewMessage,
        onMessageDeleted = onMessageDeleted,
        onTypingStatusChanged = onTypingStatusChanged,
        onPresenceUpdated = onPresenceUpdated
    ).apply { connect() }
}

class SyndicWebSocketManager(
    private val client: OkHttpClient,
    private val baseUrl: String,
    private val token: String,
    private val deviceId: String,
    private val circleId: String,
    private val currentUserId: String,
    private val onNewMessage: () -> Unit,
    private val onMessageDeleted: (String) -> Unit,
    private val onTypingStatusChanged: (userId: String, isTyping: Boolean) -> Unit,
    private val onPresenceUpdated: (userId: String, presence: String) -> Unit
) {
    private var webSocket: okhttp3.WebSocket? = null
    private var ref = 1

    fun connect() {
        val wsUrl = baseUrl.replace("http://", "ws://").replace("https://", "wss://") +
            "/socket/websocket?token=$token&device_id=$deviceId"
        val request = Request.Builder().url(wsUrl).build()
        webSocket = client.newWebSocket(request, object : okhttp3.WebSocketListener() {
            override fun onOpen(webSocket: okhttp3.WebSocket, response: okhttp3.Response) {
                val joinPayload = JSONObject().apply {
                    put("topic", "circle:$circleId")
                    put("event", "phx_join")
                    put("payload", JSONObject())
                    put("ref", "${ref++}")
                }
                webSocket.send(joinPayload.toString())

                // Topik pribadi `user:<id>`: menerima update presence pengguna lain
                // yang sudah disaring setelan privacy di server.
                if (currentUserId.isNotBlank()) {
                    val userJoin = JSONObject().apply {
                        put("topic", "user:$currentUserId")
                        put("event", "phx_join")
                        put("payload", JSONObject())
                        put("ref", "${ref++}")
                    }
                    webSocket.send(userJoin.toString())
                }
            }

            override fun onMessage(webSocket: okhttp3.WebSocket, text: String) {
                runCatching {
                    val obj = JSONObject(text)
                    val event = obj.optString("event")
                    if (event == "message_sent" || event == "new_message" || event == "ping_dispatched" || event == "message_acked" || event == "broadcast") {
                        onNewMessage()
                    } else if (event == "message_deleted") {
                        val deletedId = obj.optJSONObject("payload")?.optString("message_id").orEmpty()
                        if (deletedId.isNotEmpty()) onMessageDeleted(deletedId)
                    } else if (event == "user_typing") {
                        val payload = obj.optJSONObject("payload")
                        val userId = payload?.optString("user_id").orEmpty()
                        val isTyping = payload?.optBoolean("typing", true) ?: true
                        if (userId.isNotEmpty()) {
                            onTypingStatusChanged(userId, isTyping)
                        }
                    } else if (event == "presence_updated") {
                        val payload = obj.optJSONObject("payload")
                        val userId = payload?.optString("user_id").orEmpty()
                        val presence = payload?.optString("presence").orEmpty()
                        if (userId.isNotEmpty() && presence.isNotEmpty()) {
                            onPresenceUpdated(userId, presence)
                        }
                    }
                }
            }

            override fun onFailure(webSocket: okhttp3.WebSocket, t: Throwable, response: okhttp3.Response?) {
                // Polling fallback remains active
            }
        })
    }

    fun sendTypingStatus(isTyping: Boolean) {
        val payload = JSONObject().apply {
            put("topic", "circle:$circleId")
            put("event", "user_typing")
            put("payload", JSONObject().apply { put("typing", isTyping) })
            put("ref", "${ref++}")
        }
        webSocket?.send(payload.toString())
    }

    fun disconnect() {
        webSocket?.close(1000, "Closed")
        webSocket = null
    }
}
