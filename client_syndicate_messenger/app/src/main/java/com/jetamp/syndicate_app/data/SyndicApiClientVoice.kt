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

// ------------------------------------------------------------------
// Voice note E2EE (presigned URL <-> object storage, byte tak lewat server)
// ------------------------------------------------------------------

/** Menandatangani slot unggah voice note. Mengembalikan storage_key + upload_url. */
internal suspend fun SyndicApiClient.presignVoiceUpload(mimeType: String): Result<VoiceUploadSlot> =
    withContext(Dispatchers.IO) {
        runCatching {
            val payload = JSONObject().apply { put("mime_type", mimeType) }
            val respJson = postJson("/api/media/presign/upload", payload, authenticated = true)
            VoiceUploadSlot(
                storageKey = respJson.getString("storage_key"),
                uploadUrl = respJson.getString("upload_url")
            )
        }
    }

/** PUT blob terenkripsi langsung ke object storage (API presigned, tanpa header auth). */
internal suspend fun SyndicApiClient.uploadEncryptedBlob(uploadUrl: String, bytes: ByteArray): Result<Unit> =
    withContext(Dispatchers.IO) {
        runCatching {
            val body = bytes.toRequestBody("application/octet-stream".toMediaType())
            val request = Request.Builder().url(uploadUrl).put(body).build()
            http.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) {
                    val msg = resp.body?.string().orEmpty()
                    error("HTTP ${resp.code}: $msg")
                }
            }
            Unit
        }
    }

/** Mengirim metadata voice note (kind = "voice") ke ruang chat. Byte audio tidak ikut. */
internal suspend fun SyndicApiClient.sendVoiceMessage(
    roomType: String,
    circleId: String,
    storageKey: String,
    aesKeyBase64: String,
    ivBase64: String,
    durationMs: Int,
    waveform: List<Int>,
    sizeBytes: Long,
    mimeType: String,
    localPath: String,
    label: String? = null
): Result<MessageItem> = withContext(Dispatchers.IO) {
    runCatching {
        val messageLabel = label ?: "Pesan Suara (${formatVoiceDuration(durationMs)})"
        val waveformArr = org.json.JSONArray().apply { waveform.forEach { put(it) } }
        val payload = JSONObject().apply {
            put("kind", "voice")
            put("body", messageLabel)
            put("metadata", JSONObject().apply {
                put("storage_key", storageKey)
                put("media_key", aesKeyBase64)
                put("iv", ivBase64)
                put("duration_ms", durationMs)
                put("waveform", waveformArr)
                put("size_bytes", sizeBytes)
                put("mime_type", mimeType)
            })
        }
        val respJson = postJson("${roomPathPrefix(roomType)}/$circleId/messages", payload, authenticated = true)
        val m = respJson.getJSONObject("message")
        val item = MessageItem(
            id = m.getString("id"),
            roomType = m.optString("room_type", roomType).ifEmpty { roomType },
            circleId = m.optString("room_id", m.optString("circle_id", circleId)).ifEmpty { circleId },
            senderId = m.getString("sender_id"),
            kind = "voice",
            body = messageLabel,
            mediaKey = aesKeyBase64,
            mimeType = mimeType,
            sizeBytes = sizeBytes,
            localPath = localPath,
            insertedAt = m.optString("inserted_at", ""),
            durationMs = durationMs,
            waveform = waveform,
            iv = ivBase64,
            voiceStorageKey = storageKey,
            localPaths = listOf(localPath)
        )
        localStore.upsertMessages(listOf(item))
        item
    }
}

/** Menandatangani URL unduh untuk voice note (hanya bila pemanggil anggota circle terkait). */
internal suspend fun SyndicApiClient.presignVoiceDownload(storageKey: String): Result<String> =
    withContext(Dispatchers.IO) {
        runCatching {
            val payload = JSONObject().apply { put("storage_key", storageKey) }
            val respJson = postJson("/api/media/presign/download", payload, authenticated = true)
            respJson.getString("download_url")
        }
    }

/**
 * Mengunduh blob voice note, mendekripsi AES-256-GCM, lalu menyimpan audio mentah
 * di cache lokal agar bisa diputar ExoPlayer.
 */
internal suspend fun SyndicApiClient.downloadVoiceToLocal(message: MessageItem): Result<File> =
    withContext(Dispatchers.IO) {
        runCatching {
            val existing = message.localPath?.let { File(it) }?.takeIf { it.exists() && it.length() > 0 }
            if (existing != null) return@runCatching existing

            val storageKey = message.voiceStorageKey ?: error("Storage key voice tidak ada")
            val key = message.mediaKey ?: error("Kunci media voice tidak ada")
            val iv = message.iv ?: error("IV voice tidak ada")

            val downloadUrl = presignVoiceDownload(storageKey).getOrThrow()
            val cipherBytes = http.newCall(Request.Builder().url(downloadUrl).get().build())
                .execute().use { resp ->
                    if (!resp.isSuccessful) error("HTTP ${resp.code}")
                    resp.body?.bytes() ?: error("Body unduhan kosong")
                }
            val plainBytes = SyndicVoiceCrypto.decrypt(cipherBytes, key, iv)

            val fileName = voiceFileName(message.mimeType)
            val safeKey = "voice_${storageKey.replace("/", "_")}"
            val targetFile = localStore.cachedFileForKey(safeKey, fileName)
            targetFile.writeBytes(plainBytes)
            localStore.updateMessageLocalPath(message.id, targetFile.absolutePath)
            targetFile
        }
    }
