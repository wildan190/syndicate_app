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

class SyndicApiClient(context: Context) {

    private val prefs = context.getSharedPreferences("syndic_prefs", Context.MODE_PRIVATE)
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    init {
        // Auto-heal endpoint: tunnel dev (ngrok / devtunnels) berganti tiap sesi,
        // jadi bila URL tersimpan masih menunjuk host tunnel lama (sudah mati),
        // ganti ke default terbaru. Host kustom non-tunnel dibiarkan.
        val stored = prefs.getString("base_url", null)
        val isTunnelHost = stored?.contains("ngrok-free.app") == true ||
            stored?.contains("devtunnels.ms") == true
        if (!stored.isNullOrBlank() &&
            isTunnelHost &&
            stored.trim().trimEnd('/') != DEFAULT_BASE_URL
        ) {
            prefs.edit().putString("base_url", DEFAULT_BASE_URL).apply()
        }
    }

    val localStore = SyndicLocalStore(context.applicationContext)

    /**
     * Cache memori peerId -> circle "direct". Dipakai agar membuka chat dari daftar
     * kontak bisa instan (tanpa menunggu round-trip `ensureDirectCircle` ke server).
     * Diisi dari [listCircles] & [ensureDirectCircle].
     */
    private val directCircleCache = java.util.concurrent.ConcurrentHashMap<String, CircleItem>()

    /** Cari circle direct yang sudah dikenal untuk [peerId] tanpa memanggil jaringan. */
    fun findCachedDirectCircle(peerId: String): CircleItem? = directCircleCache[peerId]

    private fun rememberDirectCircles(circles: List<CircleItem>) {
        circles.forEach { circle ->
            if (circle.kind == "direct" || circle.memberCount <= 2) {
                circle.members.forEach { member ->
                    if (member.id.isNotBlank()) directCircleCache[member.id] = circle
                }
            }
        }
    }

    private val http = OkHttpClient.Builder()
        .connectionPool(ConnectionPool(5, 30, TimeUnit.SECONDS))
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()

    /**
     * Memangkas koneksi idle & cache jaringan saat terjadi pemangkasan memori ZRAM.
     */
    fun trimMemory() {
        runCatching {
            http.connectionPool.evictAll()
            http.cache?.evictAll()
        }
    }

    var baseUrl: String
        get() = prefs.getString("base_url", DEFAULT_BASE_URL) ?: DEFAULT_BASE_URL
        set(value) {
            prefs.edit().putString("base_url", value.trim().trimEnd('/')).apply()
        }

    var token: String?
        get() = prefs.getString("auth_token", null)
        set(value) {
            prefs.edit().putString("auth_token", value).apply()
        }

    val hardwareModel: String
        get() {
            val brand = Build.MANUFACTURER.trim().replaceFirstChar { it.uppercase() }
            val model = Build.MODEL.trim()
            val fullModel = if (model.startsWith(brand, ignoreCase = true)) model else "$brand $model"
            return "$fullModel (Android ${Build.VERSION.RELEASE})"
        }

    val deviceId: String
        @SuppressLint("HardwareIds")
        get() {
            val androidId = Settings.Secure.getString(
                appContext.contentResolver,
                Settings.Secure.ANDROID_ID
            )?.take(8) ?: "unknown"
            val modelSlug = Build.MODEL.replace(Regex("[^A-Za-z0-9-]"), "")
            return "$modelSlug-$androidId"
        }

    /** Application context (dipakai modul voice note: recorder & player). */
    val appContext = context.applicationContext

    fun clearSession() {
        prefs.edit().remove("auth_token").remove("cached_profile").apply()
        // Bersihkan data lokal agar akun berikutnya tidak mewarisi circle/pesan akun sebelumnya
        // (yang bisa memicu pengiriman ke circle non-member -> 403 forbidden).
        localStore.clearAllData()
    }

    /**
     * Simpan profil terakhir ke disk. Dipakai agar aplikasi tetap tahu siapa user
     * yang sedang login saat perangkat sedang offline (getProfile gagal), sehingga
     * kehilangan koneksi tidak diperlakukan sebagai logout.
     */
    fun cacheProfile(profile: UserProfile) {
        runCatching {
            val obj = JSONObject().apply {
                put("id", profile.id)
                put("email", profile.email)
                put("pin", profile.pin)
                put("display_name", profile.displayName)
                put("bio_status", profile.bioStatus)
                put("avatar_url", profile.avatarUrl)
                put("presence", profile.presence)
                put("last_seen_at", profile.lastSeenAt)
                put("read_receipts_enabled", profile.readReceiptsEnabled)
                put("bio_privacy", profile.bioPrivacy)
                put("presence_privacy", profile.presencePrivacy)
                put("last_seen_privacy", profile.lastSeenPrivacy)
                put("privacy_exceptions", JSONObject(profile.privacyExceptions))
            }
            prefs.edit().putString("cached_profile", obj.toString()).apply()
        }
    }

    /** Profil terakhir yang tersimpan di disk (null bila belum pernah login sukses). */
    fun cachedProfile(): UserProfile? = runCatching {
        prefs.getString("cached_profile", null)?.let { parseUser(JSONObject(it)) }
    }.getOrNull()

    suspend fun healthCheck(): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder().url("$baseUrl/api/health").get().build()
            http.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) error("HTTP ${resp.code}: $body")
                body
            }
        }
    }

    suspend fun register(email: String, password: String, displayName: String): Result<UserProfile> =
        withContext(Dispatchers.IO) {
            runCatching {
                val payload = JSONObject().apply {
                    put("email", email)
                    put("password", password)
                    put("display_name", displayName)
                }
                val respJson = postJson("/api/auth/register", payload, authenticated = false)
                parseUser(respJson.getJSONObject("user"))
            }
        }

    suspend fun login(email: String, password: String): Result<UserProfile> =
        withContext(Dispatchers.IO) {
            runCatching {
                val payload = JSONObject().apply {
                    put("email", email)
                    put("password", password)
                    put("device_id", deviceId)
                    put("device_name", hardwareModel)
                }
                val respJson = postJson("/api/auth/login", payload, authenticated = false)
                token = respJson.getString("token")
                parseUser(respJson.getJSONObject("user"))
            }
        }

    suspend fun getProfile(): Result<UserProfile> = withContext(Dispatchers.IO) {
        runCatching {
            val respJson = getJson("/api/profile")
            parseUser(respJson.getJSONObject("profile"))
        }
    }

    suspend fun updateProfile(
        displayName: String,
        bioStatus: String,
        presence: String,
        avatarUrl: String? = null,
        readReceiptsEnabled: Boolean? = null,
        bioPrivacy: String? = null,
        presencePrivacy: String? = null,
        lastSeenPrivacy: String? = null
    ): Result<UserProfile> = withContext(Dispatchers.IO) {
        runCatching {
            val payload = JSONObject().apply {
                put("display_name", displayName)
                put("bio_status", bioStatus)
                put("presence", presence.lowercase())
                if (avatarUrl != null) put("avatar_url", avatarUrl)
                if (readReceiptsEnabled != null) put("read_receipts_enabled", readReceiptsEnabled)
                if (bioPrivacy != null) put("bio_privacy", bioPrivacy)
                if (presencePrivacy != null) put("presence_privacy", presencePrivacy)
                if (lastSeenPrivacy != null) put("last_seen_privacy", lastSeenPrivacy)
            }
            val respJson = patchJson("/api/profile", payload)
            parseUser(respJson.getJSONObject("profile"))
        }
    }

    /** Menghapus foto profil (set avatar_url = null di server). */
    suspend fun clearAvatar(): Result<UserProfile> = withContext(Dispatchers.IO) {
        runCatching {
            val payload = JSONObject().apply { put("avatar_url", JSONObject.NULL) }
            val respJson = patchJson("/api/profile", payload)
            parseUser(respJson.getJSONObject("profile"))
        }
    }

    /** Mengganti daftar pengecualian per-kontak untuk satu field privacy (bio/presence/last_seen). */
    suspend fun updatePrivacyExceptions(field: String, excludedUserIds: List<String>): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val payload = JSONObject().apply {
                    put("field", field)
                    put("excluded_user_ids", org.json.JSONArray(excludedUserIds))
                }
                putJson("/api/privacy/exceptions", payload)
                Unit
            }
        }

    suspend fun lookupPin(pin: String): Result<UserProfile> = withContext(Dispatchers.IO) {
        runCatching {
            val respJson = getJson("/api/pin/lookup/${pin.trim().uppercase()}")
            parseUser(respJson.getJSONObject("user"))
        }
    }

    suspend fun requestContact(pin: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val payload = JSONObject().apply { put("pin", pin.trim().uppercase()) }
            postJson("/api/contacts/request", payload, authenticated = true)
            Unit
        }
    }

    suspend fun acceptContact(contactId: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            postJson("/api/contacts/$contactId/accept", JSONObject(), authenticated = true)
            Unit
        }
    }

    suspend fun listContacts(): Result<List<ContactItem>> = withContext(Dispatchers.IO) {
        runCatching {
            val respJson = getJson("/api/contacts")
            val arr = respJson.getJSONArray("contacts")
            List(arr.length()) { i ->
                val c = arr.getJSONObject(i)
                val req = c.getJSONObject("requester")
                val rec = c.getJSONObject("recipient")
                ContactItem(
                    id = c.getString("id"),
                    status = c.getString("status"),
                    acceptedAt = c.optString("accepted_at").takeIf { it.isNotEmpty() && it != "null" },
                    requester = ContactUser(
                        id = req.getString("id"),
                        pin = req.getString("pin"),
                        displayName = req.getString("display_name"),
                        presence = req.optString("presence", "offline"),
                        avatarUrl = req.optString("avatar_url").takeIf { it.isNotEmpty() && it != "null" },
                        lastSeenAt = req.optString("last_seen_at").takeIf { it.isNotEmpty() && it != "null" }
                    ),
                    recipient = ContactUser(
                        id = rec.getString("id"),
                        pin = rec.getString("pin"),
                        displayName = rec.getString("display_name"),
                        presence = rec.optString("presence", "offline"),
                        avatarUrl = rec.optString("avatar_url").takeIf { it.isNotEmpty() && it != "null" },
                        lastSeenAt = rec.optString("last_seen_at").takeIf { it.isNotEmpty() && it != "null" }
                    )
                )
            }
        }
    }

    suspend fun listCircles(): Result<List<CircleItem>> = withContext(Dispatchers.IO) {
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
            localStore.syncCircles(list)
            rememberDirectCircles(list)
            list
        }
    }

    suspend fun createCircle(name: String, kind: String = "group"): Result<CircleItem> =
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

    suspend fun ensureDirectCircle(targetUserId: String): Result<CircleItem> =
        withContext(Dispatchers.IO) {
            runCatching {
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

    suspend fun addCircleMember(circleId: String, userId: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val payload = JSONObject().apply { put("user_id", userId) }
                postJson("/api/circles/$circleId/members", payload, authenticated = true)
                Unit
            }
        }

    suspend fun listMessages(circleId: String): Result<List<MessageItem>> =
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
                localStore.upsertMessages(remote)
                localStore.getMessages(circleId)
            }
        }

    suspend fun uploadMedia(file: File, fileName: String, mimeType: String): Result<UploadedMedia> =
        withContext(Dispatchers.IO) {
            runCatching {
                val mediaType = mimeType.toMediaType()
                val rawBytes = file.readBytes()
                val decryptedBytes = SyndicCrypt.decryptBytes(rawBytes)
                val body = decryptedBytes.toRequestBody(mediaType)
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

    suspend fun sendMediaMessage(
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
            val respJson = postJson("/api/circles/$circleId/messages", payload, authenticated = true)
            val m = respJson.getJSONObject("message")
            val item = MessageItem(
                id = m.getString("id"),
                circleId = circleId,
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

    suspend fun downloadMediaToLocal(message: MessageItem): Result<File> =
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

    // ------------------------------------------------------------------
    // Voice note E2EE (presigned URL <-> object storage, byte tak lewat server)
    // ------------------------------------------------------------------

    /** Menandatangani slot unggah voice note. Mengembalikan storage_key + upload_url. */
    suspend fun presignVoiceUpload(mimeType: String): Result<VoiceUploadSlot> =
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
    suspend fun uploadEncryptedBlob(uploadUrl: String, bytes: ByteArray): Result<Unit> =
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

    /** Mengirim metadata voice note (kind = "voice") ke circle. Byte audio tidak ikut. */
    suspend fun sendVoiceMessage(
        circleId: String,
        storageKey: String,
        aesKeyBase64: String,
        ivBase64: String,
        durationMs: Int,
        waveform: List<Int>,
        sizeBytes: Long,
        mimeType: String,
        localPath: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val label = "Pesan Suara (${formatVoiceDuration(durationMs)})"
            val waveformArr = org.json.JSONArray().apply { waveform.forEach { put(it) } }
            val payload = JSONObject().apply {
                put("kind", "voice")
                put("body", label)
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
            val respJson = postJson("/api/circles/$circleId/messages", payload, authenticated = true)
            val m = respJson.getJSONObject("message")
            val item = MessageItem(
                id = m.getString("id"),
                circleId = circleId,
                senderId = m.getString("sender_id"),
                kind = "voice",
                body = label,
                mediaKey = aesKeyBase64,
                mimeType = mimeType,
                sizeBytes = sizeBytes,
                localPath = localPath,
                insertedAt = m.optString("inserted_at", ""),
                durationMs = durationMs,
                waveform = waveform,
                iv = ivBase64,
                voiceStorageKey = storageKey
            )
            localStore.upsertMessages(listOf(item))
            Unit
        }
    }

    /** Menandatangani URL unduh untuk voice note (hanya bila pemanggil anggota circle terkait). */
    suspend fun presignVoiceDownload(storageKey: String): Result<String> =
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
    suspend fun downloadVoiceToLocal(message: MessageItem): Result<File> =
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

    private fun voiceFileName(mimeType: String?): String = when {
        mimeType?.contains("ogg") == true -> "voice.ogg"
        mimeType?.contains("mp4") == true || mimeType?.contains("m4a") == true ||
            mimeType?.contains("aac") == true -> "voice.m4a"
        else -> "voice.bin"
    }

    private fun parseWaveform(arr: org.json.JSONArray?): List<Int> {
        if (arr == null) return emptyList()
        return List(arr.length()) { i -> arr.optInt(i, 0) }
    }

    private val avatarMemoryCache = java.util.concurrent.ConcurrentHashMap<String, File>()

    suspend fun downloadAvatarToLocal(avatarUrl: String): Result<File> =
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

    suspend fun sendMessage(circleId: String, body: String): Result<Unit> =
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

    suspend fun sendPing(circleId: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            postJson("/api/circles/$circleId/ping", JSONObject(), authenticated = true)
            Unit
        }
    }

    suspend fun ackMessage(messageId: String, ackType: String = "read"): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val payload = JSONObject().apply { put("ack_type", ackType) }
                postJson("/api/messages/$messageId/ack", payload, authenticated = true)
                Unit
            }
        }

    suspend fun deleteMessage(messageId: String): Result<Unit> =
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

    suspend fun deleteCircle(circleId: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val req = Request.Builder().url("$baseUrl/api/circles/$circleId").delete().build()
                val builder = req.newBuilder()
                applyAuth(builder, true)
                http.newCall(builder.build()).execute().use { resp ->
                    if (!resp.isSuccessful && resp.code != 404) {
                        error("HTTP ${resp.code}: ${resp.message}")
                    }
                }
                localStore.deleteCircleLocal(circleId)
                Unit
            }
        }

    suspend fun deleteContact(contactId: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val req = Request.Builder().url("$baseUrl/api/contacts/$contactId").delete().build()
                val builder = req.newBuilder()
                applyAuth(builder, true)
                http.newCall(builder.build()).execute().use { resp ->
                    if (!resp.isSuccessful && resp.code != 404) {
                        error("HTTP ${resp.code}: ${resp.message}")
                    }
                }
                Unit
            }
        }

    suspend fun blockContact(contactId: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                postJson("/api/contacts/$contactId/block", JSONObject(), authenticated = true)
                Unit
            }
        }

    suspend fun unblockContact(contactId: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val req = Request.Builder()
                    .url("$baseUrl/api/contacts/$contactId/unblock")
                    .post(JSONObject().toString().toRequestBody(jsonMediaType))
                    .build()
                val builder = req.newBuilder()
                applyAuth(builder, true)
                http.newCall(builder.build()).execute().use { resp ->
                    if (!resp.isSuccessful && resp.code != 404) {
                        error("HTTP ${resp.code}: ${resp.message}")
                    }
                }
                Unit
            }
        }

    suspend fun listFeed(): Result<List<FeedItem>> = withContext(Dispatchers.IO) {
        runCatching {
            val respJson = getJson("/api/feed")
            val arr = respJson.getJSONArray("feed")
            List(arr.length()) { i ->
                val f = arr.getJSONObject(i)
                FeedItem(
                    id = f.getString("id"),
                    authorId = f.getString("author_id"),
                    authorPin = f.optString("author_pin", ""),
                    authorDisplayName = f.optString("author_display_name", "Unknown"),
                    authorAvatarUrl = f.optString("author_avatar_url").takeIf { it.isNotEmpty() && it != "null" },
                    content = f.getString("content"),
                    mediaUrl = f.optString("media_url").takeIf { it.isNotEmpty() && it != "null" },
                    publishedAt = f.optString("published_at", ""),
                    likesCount = f.optInt("likes_count", 0),
                    likedByMe = f.optBoolean("liked_by_me", false)
                )
            }
        }
    }

    suspend fun toggleFeedLike(postId: String): Result<LikeResult> =
        withContext(Dispatchers.IO) {
            runCatching {
                val respJson = postJson("/api/feed/$postId/like", JSONObject(), authenticated = true)
                LikeResult(
                    liked = respJson.getBoolean("liked"),
                    likesCount = respJson.getInt("likes_count")
                )
            }
        }

    suspend fun publishFeed(content: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val payload = JSONObject().apply { put("content", content) }
            postJson("/api/feed", payload, authenticated = true)
            Unit
        }
    }

    private fun getJson(path: String): JSONObject {
        val builder = Request.Builder().url("$baseUrl$path").get()
        applyAuth(builder, true)
        return execute(builder.build())
    }

    private fun postJson(path: String, payload: JSONObject, authenticated: Boolean): JSONObject {
        val body = payload.toString().toRequestBody(jsonMediaType)
        val builder = Request.Builder().url("$baseUrl$path").post(body)
        applyAuth(builder, authenticated)
        return execute(builder.build())
    }

    private fun patchJson(path: String, payload: JSONObject): JSONObject {
        val body = payload.toString().toRequestBody(jsonMediaType)
        val builder = Request.Builder().url("$baseUrl$path").patch(body)
        applyAuth(builder, true)
        return execute(builder.build())
    }

    private fun putJson(path: String, payload: JSONObject): JSONObject {
        val body = payload.toString().toRequestBody(jsonMediaType)
        val builder = Request.Builder().url("$baseUrl$path").put(body)
        applyAuth(builder, true)
        return execute(builder.build())
    }

    private fun applyAuth(builder: Request.Builder, authenticated: Boolean) {
        builder.header("Accept", "application/json")
        if (authenticated) {
            val t = token ?: error("Not authenticated")
            builder.header("Authorization", "Bearer $t")
            builder.header("X-Device-Id", deviceId)
        }
    }

    private fun execute(request: Request): JSONObject {
        http.newCall(request).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                val msg = runCatching {
                    val err = JSONObject(raw)
                    err.optString("error").ifEmpty { err.optJSONObject("errors")?.toString() ?: raw }
                }.getOrDefault(raw)
                error("HTTP ${resp.code}: $msg")
            }
            return if (raw.isBlank()) JSONObject() else JSONObject(raw)
        }
    }

    private fun parseUser(u: JSONObject): UserProfile {
        return UserProfile(
            id = u.getString("id"),
            email = u.optString("email", ""),
            pin = u.getString("pin"),
            displayName = u.getString("display_name"),
            bioStatus = u.optString("bio_status", "").takeIf { it.isNotEmpty() && it != "null" } ?: "",
            avatarUrl = u.optString("avatar_url").takeIf { it.isNotEmpty() && it != "null" },
            presence = u.optString("presence", "offline").takeIf { it.isNotEmpty() && it != "null" } ?: "offline",
            lastSeenAt = u.optString("last_seen_at").takeIf { it.isNotEmpty() && it != "null" },
            readReceiptsEnabled = u.optBoolean("read_receipts_enabled", true),
            bioPrivacy = privacyValue(u, "bio_privacy"),
            presencePrivacy = privacyValue(u, "presence_privacy"),
            lastSeenPrivacy = privacyValue(u, "last_seen_privacy"),
            privacyExceptions = parsePrivacyExceptions(u.optJSONObject("privacy_exceptions"))
        )
    }

    private fun privacyValue(u: JSONObject, key: String): String =
        u.optString(key, "everyone").takeIf { it.isNotEmpty() && it != "null" } ?: "everyone"

    private fun parsePrivacyExceptions(obj: JSONObject?): Map<String, List<String>> {
        if (obj == null) return emptyMap()
        val result = mutableMapOf<String, List<String>>()
        listOf("bio", "presence", "last_seen").forEach { key ->
            val arr = obj.optJSONArray(key) ?: return@forEach
            val ids = List(arr.length()) { i -> arr.optString(i) }
                .filter { it.isNotEmpty() && it != "null" }
            if (ids.isNotEmpty()) result[key] = ids
        }
        return result
    }

    fun connectCircleWebSocket(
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

    companion object {
        const val DEFAULT_BASE_URL = "https://0w5hc37v-4000.asse.devtunnels.ms"
    }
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
