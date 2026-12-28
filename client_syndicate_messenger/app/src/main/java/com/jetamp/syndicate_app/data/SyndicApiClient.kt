package com.jetamp.syndicate_app.data

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.provider.Settings
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import okhttp3.ConnectionPool
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit

class SyndicApiClient(context: Context) {

    internal val prefs = context.getSharedPreferences("syndic_prefs", Context.MODE_PRIVATE)
    internal val jsonMediaType = "application/json; charset=utf-8".toMediaType()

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
    internal val directCircleCache = java.util.concurrent.ConcurrentHashMap<String, CircleItem>()
    internal val pendingDirectCircleDeletes =
        java.util.concurrent.ConcurrentHashMap<String, CompletableDeferred<Unit>>()
    private val deletedCircleIds = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    internal val circleDataLock = Any()
    internal val syncMutex = Mutex()

    internal fun beginDirectCircleDeletion(
        circleId: String,
        peerId: String?,
        roomType: String = "circle"
    ): Map<String, CompletableDeferred<Unit>> {
        val peerIds = directCircleCache.entries
            .filter { it.value.id == circleId }
            .mapTo(mutableSetOf()) { it.key }
        peerId?.takeIf { it.isNotBlank() }?.let(peerIds::add)

        synchronized(circleDataLock) {
            deletedCircleIds.add(circleId)
            if (roomType.equals("direct", ignoreCase = true)) {
                localStore.hideDirectLocal(circleId)
            } else {
                localStore.deleteCircleLocal(circleId)
            }
            forgetDirectCircle(circleId)
        }
        if (peerIds.isEmpty()) return emptyMap()

        val barrier = CompletableDeferred<Unit>()
        val pending = peerIds.associateWith { barrier }
        pending.forEach { (id, completion) -> pendingDirectCircleDeletes[id] = completion }
        return pending
    }

    internal fun completeDirectCircleDeletion(
        pending: Map<String, CompletableDeferred<Unit>>
    ) {
        pending.forEach { (peerId, completion) ->
            pendingDirectCircleDeletes.remove(peerId, completion)
            completion.complete(Unit)
        }
    }

    internal fun forgetDirectCircle(circleId: String) {
        synchronized(circleDataLock) {
            directCircleCache.entries
                .filter { it.value.id == circleId }
                .forEach { directCircleCache.remove(it.key, it.value) }
        }
    }

    internal fun isCircleDeleted(circleId: String): Boolean =
        deletedCircleIds.contains(circleId)

    /** Direct deletion is device-local; SQLite visibility is authoritative after reactivation. */
    internal fun isRoomDeleted(roomType: String, roomId: String): Boolean =
        if (roomType.equals("direct", ignoreCase = true)) {
            localStore.isDirectHidden(roomId)
        } else {
            isCircleDeleted(roomId)
        }

    internal fun restoreCircleAfterDeleteFailure(circleId: String) {
        synchronized(circleDataLock) {
            deletedCircleIds.remove(circleId)
        }
    }

    /** A new message reactivates a device-hidden direct room and its in-memory tombstone. */
    internal fun restoreDirectAfterIncomingMessage(roomId: String) {
        synchronized(circleDataLock) {
            deletedCircleIds.remove(roomId)
        }
    }

    internal fun directPeerIdFor(circleId: String, currentUserId: String): String? =
        directCircleCache.entries.firstOrNull {
            it.value.id == circleId && it.key != currentUserId
        }?.key

    internal fun rememberDirectCircles(directs: List<CircleItem>) {
        synchronized(circleDataLock) {
            val activeDirects = directs.filter {
                it.kind.equals("direct", ignoreCase = true) &&
                    !deletedCircleIds.contains(it.id) &&
                    !localStore.isDirectHidden(it.id)
            }
            val currentDirectIds = activeDirects.mapTo(mutableSetOf()) { it.id }
            directCircleCache.entries
                .filter { it.value.id !in currentDirectIds }
                .forEach { directCircleCache.remove(it.key, it.value) }

            activeDirects.forEach { direct ->
                direct.members.forEach { peer ->
                    if (peer.id.isNotBlank()) directCircleCache[peer.id] = direct
                }
            }
        }
    }

    internal val http = OkHttpClient.Builder()
        .addInterceptor { chain ->
            try {
                chain.proceed(chain.request())
            } catch (error: IOException) {
                throw IOException(
                    "Koneksi ke server bermasalah. Periksa jaringan Anda dan coba lagi.",
                    error
                )
            }
        }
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

    internal fun getJson(path: String): JSONObject {
        val builder = Request.Builder().url("$baseUrl$path").get()
        applyAuth(builder, true)
        return execute(builder.build())
    }

    internal fun postJson(path: String, payload: JSONObject, authenticated: Boolean): JSONObject {
        val body = payload.toString().toRequestBody(jsonMediaType)
        val builder = Request.Builder().url("$baseUrl$path").post(body)
        applyAuth(builder, authenticated)
        return execute(builder.build())
    }

    internal fun patchJson(path: String, payload: JSONObject): JSONObject {
        val body = payload.toString().toRequestBody(jsonMediaType)
        val builder = Request.Builder().url("$baseUrl$path").patch(body)
        applyAuth(builder, true)
        return execute(builder.build())
    }

    internal fun putJson(path: String, payload: JSONObject): JSONObject {
        val body = payload.toString().toRequestBody(jsonMediaType)
        val builder = Request.Builder().url("$baseUrl$path").put(body)
        applyAuth(builder, true)
        return execute(builder.build())
    }

    internal fun applyAuth(builder: Request.Builder, authenticated: Boolean) {
        builder.header("Accept", "application/json")
        if (authenticated) {
            val t = token ?: error("Not authenticated")
            builder.header("Authorization", "Bearer $t")
            builder.header("X-Device-Id", deviceId)
        }
    }

    internal fun execute(request: Request): JSONObject {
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

    internal fun parseUser(u: JSONObject): UserProfile {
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

    internal fun privacyValue(u: JSONObject, key: String): String =
        u.optString(key, "everyone").takeIf { it.isNotEmpty() && it != "null" } ?: "everyone"

    internal fun parsePrivacyExceptions(obj: JSONObject?): Map<String, List<String>> {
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

    internal fun voiceFileName(mimeType: String?): String = when {
        mimeType?.contains("ogg") == true -> "voice.ogg"
        mimeType?.contains("mp4") == true || mimeType?.contains("m4a") == true ||
            mimeType?.contains("aac") == true -> "voice.m4a"
        else -> "voice.bin"
    }

    internal fun parseWaveform(arr: org.json.JSONArray?): List<Int> {
        if (arr == null) return emptyList()
        return List(arr.length()) { i -> arr.optInt(i, 0) }
    }

    internal val avatarMemoryCache = java.util.concurrent.ConcurrentHashMap<String, File>()

    companion object {
        const val DEFAULT_BASE_URL = "https://0w5hc37v-4000.asse.devtunnels.ms"
    }
}
