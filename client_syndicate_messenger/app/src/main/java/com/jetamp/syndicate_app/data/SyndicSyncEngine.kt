package com.jetamp.syndicate_app.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

/** Flushes durable, idempotent user mutations in insertion order after connectivity returns. */
internal suspend fun SyndicApiClient.syncPendingOperations(): Result<Int> = syncMutex.withLock { withContext(Dispatchers.IO) {
    runCatching {
        var completed = 0
        for (operation in localStore.pendingOperations()) {
            try {
                val payload = JSONObject(operation.payload)
                when (operation.type) {
                    "contact_request" -> { postJson("/api/contacts/request", payload, authenticated = true); listContacts().getOrThrow() }
                    "contact_accept" -> { postJson("/api/contacts/${payload.getString("contact_id")}/accept", JSONObject(), authenticated = true); listContacts().getOrThrow() }
                    "contact_delete" -> { deleteJson("/api/contacts/${payload.getString("contact_id")}"); listContacts().getOrThrow() }
                    "contact_block" -> { postJson("/api/contacts/${payload.getString("contact_id")}/block", JSONObject(), authenticated = true); listContacts().getOrThrow() }
                    "contact_unblock" -> { postJson("/api/contacts/${payload.getString("contact_id")}/unblock", JSONObject(), authenticated = true); listContacts().getOrThrow() }
                    "message_delete" -> {
                        val messageId = payload.getString("message_id")
                        val request = okhttp3.Request.Builder().url("$baseUrl/api/messages/$messageId").delete().build()
                        val builder = request.newBuilder()
                        applyAuth(builder, true)
                        http.newCall(builder.build()).execute().use { response ->
                            if (!response.isSuccessful && response.code != 404) error("HTTP ${response.code}: ${response.message}")
                        }
                    }
                    "circle_create" -> {
                        val created = createCircle(payload.getString("name")).getOrThrow()
                        localStore.remapLocalCircle(payload.getString("local_id"), created)
                    }
                    "circle_delete" -> {
                        deleteJson("/api/circles/${payload.getString("circle_id")}")
                    }
                    "circle_add_member" -> {
                        val circleId = payload.getString("circle_id")
                        val userId = payload.getString("user_id")
                        postJson("/api/circles/$circleId/members", JSONObject().put("user_id", userId), authenticated = true)
                        listCircles().getOrThrow()
                    }
                    "feed_publish" -> {
                        postJson("/api/feed", JSONObject().put("content", payload.getString("content")), authenticated = true)
                        val latest = listFeed().getOrThrow()
                        val localId = payload.optString("local_id")
                        if (localId.isNotBlank()) localStore.deleteFeedItem(localId)
                        localStore.upsertFeed(latest)
                    }
                    "story_publish" -> {
                        val storyPayload = JSONObject().put("content", payload.optString("content"))
                        val localPath = payload.optString("local_path").takeIf { it.isNotBlank() }
                        if (localPath != null) {
                            val file = java.io.File(localPath)
                            if (!file.exists()) error("Foto story lokal tidak ditemukan")
                            val fileName = payload.optString("file_name", file.name)
                            val mimeType = payload.optString("mime_type", "image/jpeg")
                            val uploaded = uploadMedia(file, fileName, mimeType).getOrThrow()
                            storyPayload.put("media_url", uploaded.mediaUrl).put("media_type", "image")
                        }
                        postJson("/api/stories", storyPayload, authenticated = true)
                        cachedProfile()?.id?.let { userId -> listStories(userId).getOrThrow() }
                    }
                    "feed_like" -> {
                        val latest = listFeed().getOrThrow()
                        val postId = payload.getString("post_id")
                        val desired = payload.getBoolean("liked")
                        val current = latest.firstOrNull { it.id == postId }?.likedByMe
                        if (current != null && current != desired) {
                            postJson("/api/feed/$postId/like", JSONObject(), authenticated = true)
                        }
                        listFeed().getOrThrow().also(localStore::upsertFeed)
                    }
                    "profile_update" -> {
                        val response = patchJson("/api/profile", payload)
                        val remote = parseUser(response.getJSONObject("profile"))
                        val pendingAvatar = localStore.pendingOperations().firstOrNull { it.type == "profile_avatar_upload" }
                        val merged = if (pendingAvatar != null) {
                            val path = runCatching { JSONObject(pendingAvatar.payload).getString("local_path") }.getOrNull()
                            if (path != null) remote.copy(avatarUrl = "local://$path") else remote
                        } else remote
                        merged.also(::cacheProfile)
                    }
                    "profile_clear_avatar" -> {
                        val response = patchJson("/api/profile", JSONObject().put("avatar_url", JSONObject.NULL))
                        parseUser(response.getJSONObject("profile")).also(::cacheProfile)
                    }
                    "profile_avatar_upload" -> {
                        val file = java.io.File(payload.getString("local_path"))
                        if (!file.exists()) error("Foto profil lokal tidak ditemukan")
                        val upload = uploadMedia(file, "avatar.jpg", "image/jpeg").getOrThrow()
                        val response = patchJson("/api/profile", JSONObject().put("avatar_url", upload.mediaUrl))
                        parseUser(response.getJSONObject("profile")).also(::cacheProfile)
                    }
                    "privacy_exceptions" -> putJson("/api/privacy/exceptions", payload)
                    else -> error("Unsupported pending operation: ${operation.type}")
                }
                localStore.completeOperation(operation.id, operation.payload)
                completed++
            } catch (error: Throwable) {
                localStore.incrementOperationAttempts(operation.id, operation.payload)
                throw error
            }
        }
        cachedProfile()?.id?.let { userId ->
            localStore.failedOutgoingMessages(userId).filter { it.kind == "text" && it.deliveredAt == "failed" }.forEach { pending ->
                val targetRoom = if (pending.circleId.startsWith(DRAFT_CIRCLE_PREFIX)) {
                    val peerId = pending.circleId.removePrefix(DRAFT_CIRCLE_PREFIX)
                    val direct = ensureDirectCircle(peerId).getOrThrow()
                    localStore.moveMessageToRoom(pending.id, "direct", direct.id)
                    direct.id
                } else pending.circleId
                val encrypted = if (SyndicCrypt.isE2EEEncrypted(pending.body)) pending.body
                else SyndicCrypt.encryptE2EE(pending.body, targetRoom)
                val canonical = sendMessage(pending.roomType, targetRoom, encrypted).getOrThrow()
                localStore.replaceOptimisticMessage(pending.id, canonical)
                completed++
            }
            localStore.failedOutgoingMessages(userId).filter { (it.kind == "media" || it.kind == "voice") && it.deliveredAt == "failed" }.forEach { pending ->
                val paths = pending.localPaths.ifEmpty { listOfNotNull(pending.localPath) }
                require(paths.isNotEmpty()) { "Lampiran lokal tidak tersedia" }
                if (pending.kind == "media") {
                    val uploaded = paths.map { path ->
                        val file = java.io.File(path)
                        require(file.exists()) { "File lampiran lokal tidak ditemukan" }
                        val compressed = file // source was already cached and remains reusable
                        uploadMedia(compressed, pending.fileName ?: file.name, pending.mimeType ?: "application/octet-stream").getOrThrow()
                    }
                    val combined = UploadedMedia(
                        mediaKey = uploaded.joinToString(",") { it.mediaKey },
                        mediaUrl = uploaded.joinToString(",") { it.mediaUrl },
                        fileName = if (uploaded.size > 1) "${uploaded.size} Foto" else uploaded.first().fileName,
                        mimeType = pending.mimeType ?: uploaded.first().mimeType,
                        sizeBytes = uploaded.sumOf { it.sizeBytes }
                    )
                    sendMediaMessage(pending.roomType, pending.circleId, combined, paths.first()).getOrThrow()
                } else {
                    val file = java.io.File(paths.first())
                    require(file.exists()) { "Voice note lokal tidak ditemukan" }
                    val encrypted = SyndicVoiceCrypto.encrypt(file.readBytes())
                    val slot = presignVoiceUpload(pending.mimeType ?: "audio/mp4").getOrThrow()
                    uploadEncryptedBlob(slot.uploadUrl, encrypted.bytes).getOrThrow()
                    sendVoiceMessage(
                        roomType = pending.roomType,
                        circleId = pending.circleId,
                        storageKey = slot.storageKey,
                        aesKeyBase64 = encrypted.keyBase64,
                        ivBase64 = encrypted.ivBase64,
                        durationMs = pending.durationMs,
                        waveform = pending.waveform,
                        sizeBytes = encrypted.bytes.size.toLong(),
                        mimeType = pending.mimeType ?: "audio/mp4",
                        localPath = file.absolutePath,
                        label = pending.body
                    ).getOrThrow()
                }
                localStore.deleteMessageLocal(pending.id)
                completed++
            }
        }
        completed
    }
} }

private fun SyndicApiClient.deleteJson(path: String) {
    val request = okhttp3.Request.Builder().url("$baseUrl$path").delete().build()
    val builder = request.newBuilder()
    applyAuth(builder, true)
    http.newCall(builder.build()).execute().use { response ->
        if (!response.isSuccessful && response.code != 404) error("HTTP ${response.code}: ${response.message}")
    }
}
