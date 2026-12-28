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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.util.concurrent.TimeUnit

internal fun SyndicApiClient.connectCircleWebSocket(
    roomType: String,
    circleId: String,
    currentUserId: String,
    onNewMessage: () -> Unit,
    onMessageAcked: (messageId: String, deliveredAt: String?, readAt: String?) -> Unit,
    onMessageDeleted: (String) -> Unit,
    onTypingStatusChanged: (userId: String, isTyping: Boolean) -> Unit,
    onPresenceUpdated: (userId: String, presence: String, lastSeenAt: String?) -> Unit,
    onProfileUpdated: (PeerProfileUpdate) -> Unit
): SyndicWebSocketManager? {
    val t = token ?: return null
    return SyndicWebSocketManager(
        client = http,
        baseUrl = baseUrl,
        token = t,
        deviceId = deviceId,
        roomType = roomType,
        circleId = circleId,
        currentUserId = currentUserId,
        onNewMessage = onNewMessage,
        onMessageAcked = onMessageAcked,
        onMessageDeleted = onMessageDeleted,
        onTypingStatusChanged = onTypingStatusChanged,
        onPresenceUpdated = onPresenceUpdated,
        onProfileUpdated = onProfileUpdated
    ).apply { connect() }
}

class SyndicWebSocketManager(
    private val client: OkHttpClient,
    private val baseUrl: String,
    private val token: String,
    private val deviceId: String,
    private val roomType: String,
    private val circleId: String,
    private val currentUserId: String,
    private val onNewMessage: () -> Unit,
    private val onMessageAcked: (messageId: String, deliveredAt: String?, readAt: String?) -> Unit,
    private val onMessageDeleted: (String) -> Unit,
    private val onTypingStatusChanged: (userId: String, isTyping: Boolean) -> Unit,
    private val onPresenceUpdated: (userId: String, presence: String, lastSeenAt: String?) -> Unit,
    private val onProfileUpdated: (PeerProfileUpdate) -> Unit
) {
    private var webSocket: okhttp3.WebSocket? = null
    private var ref = 1

    fun connect() {
        val wsUrl = baseUrl.replace("http://", "ws://").replace("https://", "wss://") +
            "/socket/websocket?token=$token&device_id=$deviceId"
        val request = Request.Builder().url(wsUrl).build()
        webSocket = client.newWebSocket(request, object : okhttp3.WebSocketListener() {
            override fun onOpen(webSocket: okhttp3.WebSocket, response: okhttp3.Response) {
                // Topik ruang: "circle:<id>" untuk grup, "direct:<id>" untuk chat
                // 2 orang (domain direct terpisah dari circles di server).
                val joinPayload = JSONObject().apply {
                    put("topic", "$roomType:$circleId")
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
                    if (event == "message_acked") {
                        val payload = obj.optJSONObject("payload")
                        val messageId = payload?.optString("message_id").orEmpty()
                        if (messageId.isNotBlank()) {
                            onMessageAcked(
                                messageId,
                                payload?.optString("delivered_at")?.takeUnless { it.isBlank() || it == "null" },
                                payload?.optString("read_at")?.takeUnless { it.isBlank() || it == "null" }
                            )
                        }
                        onNewMessage()
                    } else if (event == "message_sent" || event == "new_message" || event == "ping_dispatched" || event == "broadcast") {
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
                            onPresenceUpdated(
                                userId,
                                presence,
                                payload?.optString("last_seen_at")?.takeUnless { it.isBlank() || it == "null" }
                            )
                        }
                    } else if (event == "profile_updated") {
                        // Peer mengganti foto/nama/status: payload sudah disaring
                        // server sesuai setelan privacy pemilik profil.
                        val payload = obj.optJSONObject("payload")
                        if (payload != null) {
                            val userId = payload.optString("user_id")
                                .takeUnless { it.isBlank() || it == "null" }
                                ?: payload.optString("id").takeUnless { it.isBlank() || it == "null" }
                            if (!userId.isNullOrEmpty()) {
                                onProfileUpdated(
                                    PeerProfileUpdate(
                                        userId = userId,
                                        displayName = payload.optString("display_name")
                                            .takeUnless { it.isBlank() || it == "null" },
                                        avatarUrl = payload.optString("avatar_url")
                                            .takeUnless { it.isBlank() || it == "null" },
                                        presence = payload.optString("presence")
                                            .takeUnless { it.isBlank() || it == "null" },
                                        lastSeenAt = payload.optString("last_seen_at")
                                            .takeUnless { it.isBlank() || it == "null" }
                                    )
                                )
                            }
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
            put("topic", "$roomType:$circleId")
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

/**
 * Socket kehadiran app-level: tetap terhubung selama user login sehingga server
 * menandai user ONLINE (PresenceTracker berbasis socket hidup) dan aplikasi
 * menerima update presence/profil peer pada topik pribadi `user:<id>` bahkan
 * saat tidak sedang membuka ruang chat tertentu.
 */
class SyndicPresenceSocket(private val api: SyndicApiClient) {
    private var webSocket: okhttp3.WebSocket? = null
    private var keepAliveJob: Job? = null
    private var currentUserId: String = ""
    private val joinedTopics = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    fun start(userId: String) {
        if (keepAliveJob?.isActive == true && currentUserId == userId) return
        stop()
        currentUserId = userId
        keepAliveJob = CoroutineScope(Dispatchers.IO + SupervisorJob()).launch {
            while (isActive) {
                runCatching { ensureConnected() }
                runCatching { joinCachedRooms() }
                delay(5_000)
            }
        }
    }

    fun stop() {
        keepAliveJob?.cancel()
        keepAliveJob = null
        webSocket?.close(1000, "Logout")
        webSocket = null
        joinedTopics.clear()
        currentUserId = ""
    }

    /** Force a fresh Phoenix session when the process returns from background. */
    fun reconnect() {
        val previous = webSocket
        webSocket = null
        joinedTopics.clear()
        previous?.close(1000, "Foreground refresh")
        runCatching { ensureConnected() }
    }

    private fun ensureConnected() {
        if (webSocket != null) return
        val t = api.token ?: return
        val wsUrl = api.baseUrl
            .replace("http://", "ws://")
            .replace("https://", "wss://") +
            "/socket/websocket?token=$t&device_id=${api.deviceId}"
        val opened = api.http.newWebSocket(
            okhttp3.Request.Builder().url(wsUrl).build(),
            object : okhttp3.WebSocketListener() {
                override fun onOpen(webSocket: okhttp3.WebSocket, response: okhttp3.Response) {
                    if (this@SyndicPresenceSocket.webSocket !== webSocket) return
                    joinTopic(webSocket, "user:$currentUserId")
                    joinCachedRooms(webSocket)
                }

                override fun onMessage(webSocket: okhttp3.WebSocket, text: String) {
                    runCatching {
                        val obj = JSONObject(text)
                        val topic = obj.optString("topic")
                        val event = obj.optString("event")
                        val parts = topic.split(':', limit = 2)
                        if (parts.size == 2 && (parts[0] == "circle" || parts[0] == "direct") &&
                            event in setOf("new_message", "message_sent", "message_acked", "message_deleted", "ping_dispatched", "broadcast")) {
                            val payload = obj.optJSONObject("payload")
                            CoroutineScope(Dispatchers.IO + SupervisorJob()).launch {
                                if (parts[0] == "direct" && event in setOf("new_message", "message_sent", "ping_dispatched")) {
                                    // An incoming message makes a locally hidden direct room visible again.
                                    // Refresh the room row first so SQLite can render it in Chats immediately.
                                    api.listCircles()
                                    api.restoreDirectAfterIncomingMessage(parts[1])
                                    api.localStore.unhideDirectLocal(parts[1])
                                }
                                if (event == "message_deleted") {
                                    val messageId = payload?.optString("message_id").orEmpty()
                                    if (messageId.isNotBlank()) api.localStore.hideMessage(messageId, parts[1])
                                }
                                if (event == "new_message" || event == "message_sent" || event == "ping_dispatched") {
                                    val messageId = payload?.optString("message_id").orEmpty()
                                    val senderId = payload?.optString("sender_id").orEmpty()
                                    if (messageId.isNotBlank() && senderId.isNotBlank() && senderId != currentUserId) {
                                        api.ackMessage(messageId, "delivered")
                                    }
                                }
                                api.listMessages(parts[0], parts[1])
                            }
                        }
                    }
                }

                override fun onClosed(webSocket: okhttp3.WebSocket, code: Int, reason: String) {
                    markDisconnected(webSocket)
                }

                override fun onFailure(webSocket: okhttp3.WebSocket, t: Throwable, response: okhttp3.Response?) {
                    markDisconnected(webSocket)
                }
            }
        )
        webSocket = opened
    }

    private fun joinCachedRooms() {
        webSocket?.let(::joinCachedRooms)
    }

    private fun joinCachedRooms(socket: okhttp3.WebSocket) {
        if (currentUserId.isNotBlank()) joinTopic(socket, "user:$currentUserId")
        api.localStore.getCircles().forEach { joinTopic(socket, "circle:${it.id}") }
        api.localStore.getDirectRooms().forEach { joinTopic(socket, "direct:${it.id}") }
    }

    private fun joinTopic(socket: okhttp3.WebSocket, topic: String) {
        if (topic in joinedTopics) return
        val payload = JSONObject().apply {
            put("topic", topic)
            put("event", "phx_join")
            put("payload", JSONObject())
            put("ref", "${System.nanoTime()}")
        }
        if (socket.send(payload.toString())) joinedTopics.add(topic)
    }

    private fun markDisconnected(socket: okhttp3.WebSocket) {
        if (webSocket === socket) {
            webSocket = null
            joinedTopics.clear()
        }
    }
}
