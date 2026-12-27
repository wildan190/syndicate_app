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

internal suspend fun SyndicApiClient.uploadMedia(file: File, fileName: String, mimeType: String): Result<UploadedMedia> =
    withContext(Dispatchers.IO) {
        runCatching {
            val mediaType = mimeType.toMediaType()
            val rawBytes = file.readBytes()
            val name = file.name
            val isPlaintext = name.startsWith("cam_") ||
                              name.startsWith("anno_") ||
                              name.startsWith("annotated_") ||
                              name.startsWith("opt_") ||
                              !file.absolutePath.contains("media_cache")
            val bytesToSend = if (isPlaintext) rawBytes else SyndicCrypt.decryptBytes(rawBytes)
            val body = bytesToSend.toRequestBody(mediaType)
            val multipart = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart("file", fileName, body)
                .build()

            val builder = Request.Builder()
                .url("$baseUrl/api/media/upload")
                .post(multipart)
            applyAuth(builder, true)
            val respJson = execute(builder.build())
            val m = respJson.getJSONObject("media")
            UploadedMedia(
                mediaKey = m.getString("media_key"),
                mediaUrl = m.getString("media_url"),
                fileName = m.optString("file_name", fileName),
                mimeType = m.optString("mime_type", mimeType),
                sizeBytes = m.optLong("size_bytes", file.length())
            )
        }
    }

internal suspend fun SyndicApiClient.sendMediaMessage(
    roomType: String,
    circleId: String,
    uploaded: UploadedMedia,
    localFilePath: String
): Result<Unit> = withContext(Dispatchers.IO) {
    runCatching {
        val payload = JSONObject().apply {
            put("kind", "media")
            put("body", uploaded.fileName)
            put("metadata", JSONObject().apply {
                put("media_key", uploaded.mediaKey)
                put("media_url", uploaded.mediaUrl)
                put("file_name", uploaded.fileName)
                put("mime_type", uploaded.mimeType)
                put("size_bytes", uploaded.sizeBytes)
            })
        }
        val respJson = postJson("${roomPathPrefix(roomType)}/$circleId/messages", payload, authenticated = true)
        val m = respJson.getJSONObject("message")
        val item = MessageItem(
            id = m.getString("id"),
            roomType = m.optString("room_type", roomType).ifEmpty { roomType },
            circleId = m.optString("room_id", m.optString("circle_id", circleId)).ifEmpty { circleId },
            senderId = m.getString("sender_id"),
            kind = "media",
            body = uploaded.fileName,
            mediaUrl = uploaded.mediaUrl,
            mediaKey = uploaded.mediaKey,
            mimeType = uploaded.mimeType,
            fileName = uploaded.fileName,
            sizeBytes = uploaded.sizeBytes,
            localPath = localFilePath,
            insertedAt = m.optString("inserted_at", "")
        )
        localStore.upsertMessages(listOf(item))
        Unit
    }
}

internal suspend fun SyndicApiClient.downloadMediaToLocal(message: MessageItem): Result<File> =
    withContext(Dispatchers.IO) {
        runCatching {
            val existing = message.localPath?.let { File(it) }?.takeIf { it.exists() }
            if (existing != null) return@runCatching existing

            val mediaUrl = message.mediaUrl ?: error("No media URL")
            val mediaKey = message.mediaKey ?: message.id
            val targetFile = localStore.cachedFileForKey(mediaKey, message.fileName)
            if (targetFile.exists() && targetFile.length() > 0) {
                localStore.updateMessageLocalPath(message.id, targetFile.absolutePath)
                return@runCatching targetFile
            }

            val fullUrl = if (mediaUrl.startsWith("http")) mediaUrl else "$baseUrl$mediaUrl"
            val builder = Request.Builder().url(fullUrl).get()
            applyAuth(builder, true)
            http.newCall(builder.build()).execute().use { resp ->
                if (!resp.isSuccessful) error("HTTP ${resp.code}")
                val bytes = resp.body?.bytes() ?: error("Empty body")
                val encryptedBytes = SyndicCrypt.encryptBytes(bytes)
                targetFile.writeBytes(encryptedBytes)
            }
            localStore.updateMessageLocalPath(message.id, targetFile.absolutePath)
            targetFile
        }
    }

internal suspend fun SyndicApiClient.downloadAvatarToLocal(avatarUrl: String): Result<File> =
    withContext(Dispatchers.IO) {
        runCatching {
            avatarMemoryCache[avatarUrl]?.takeIf { it.exists() && it.length() > 0 }?.let { return@runCatching it }

            val safeKey = avatarUrl.replace(Regex("[^A-Za-z0-9._-]"), "_")
            // Prefix v2: avatar disimpan sebagai plaintext yang dapat didekode BitmapFactory.
            val targetFile = localStore.cachedFileForKey("avatar_v2_$safeKey", avatarUrl.substringAfterLast("/"))
            if (targetFile.exists() && targetFile.length() > 0) {
                avatarMemoryCache[avatarUrl] = targetFile
                return@runCatching targetFile
            }

            val fullUrl = if (avatarUrl.startsWith("http")) avatarUrl else "$baseUrl$avatarUrl"
            val builder = Request.Builder().url(fullUrl).get()
            applyAuth(builder, true)
            http.newCall(builder.build()).execute().use { resp ->
                if (!resp.isSuccessful) error("HTTP ${resp.code}: ${resp.message}")
                val bytes = resp.body?.bytes() ?: error("Empty body")
                // Server menyimpan byte ter-XOR (sama seperti uploadMedia). Terapkan XOR
                // sekali lagi agar file lokal kembali ke byte gambar asli (konsisten dgn chat media).
                targetFile.writeBytes(SyndicCrypt.encryptBytes(bytes))
            }
            avatarMemoryCache[avatarUrl] = targetFile
            targetFile
        }
    }
