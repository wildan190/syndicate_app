package com.jetamp.syndicate_app.data

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.provider.Settings
import android.util.Log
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

internal fun SyndicApiClient.clearSession() {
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
internal fun SyndicApiClient.cacheProfile(profile: UserProfile) {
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
internal fun SyndicApiClient.cachedProfile(): UserProfile? = runCatching {
    prefs.getString("cached_profile", null)?.let { parseUser(JSONObject(it)) }
}.getOrNull()

internal suspend fun SyndicApiClient.healthCheck(): Result<String> = withContext(Dispatchers.IO) {
    runCatching {
        val req = Request.Builder().url("$baseUrl/api/health").get().build()
        http.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) error("HTTP ${resp.code}: $body")
            body
        }
    }
}

internal suspend fun SyndicApiClient.register(email: String, password: String, displayName: String): Result<UserProfile> =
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

internal suspend fun SyndicApiClient.login(email: String, password: String): Result<UserProfile> =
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
            val fcmToken = prefs.getString("fcm_token", null)
                ?: runCatching {
                    com.google.android.gms.tasks.Tasks.await(com.google.firebase.messaging.FirebaseMessaging.getInstance().token)
                }.onFailure { error ->
                    Log.e("SyndicFCM", "Login token retrieval failed (${error.javaClass.simpleName}): ${error.message?.take(120)}")
                }.getOrNull()
            fcmToken?.let {
                registerFcmToken(it)
            } ?: Log.w("SyndicFCM", "Login completed without an available Firebase token")
            parseUser(respJson.getJSONObject("user"))
        }
    }

internal suspend fun SyndicApiClient.registerFcmToken(fcmToken: String) = withContext(Dispatchers.IO) {
    prefs.edit().putString("fcm_token", fcmToken).apply()
    if (token.isNullOrBlank()) {
        Log.i("SyndicFCM", "FCM token cached; registration waits for authenticated session")
        return@withContext
    }
    runCatching {
        putJson("/api/device/fcm-token", JSONObject().put("token", fcmToken))
    }.onSuccess {
        Log.i("SyndicFCM", "FCM token registration succeeded")
    }.onFailure { error ->
        val status = Regex("HTTP (\\d{3})").find(error.message.orEmpty())?.groupValues?.getOrNull(1)
        Log.e(
            "SyndicFCM",
            "FCM token registration failed type=${error.javaClass.simpleName} http=${status ?: "none"}"
        )
    }
}

internal suspend fun SyndicApiClient.syncFcmToken() = withContext(Dispatchers.IO) {
    if (token.isNullOrBlank()) {
        Log.i("SyndicFCM", "Token sync skipped: no authenticated session")
        return@withContext
    }
    val fcmToken = runCatching {
        com.google.android.gms.tasks.Tasks.await(com.google.firebase.messaging.FirebaseMessaging.getInstance().token)
    }.onFailure { error ->
        Log.e("SyndicFCM", "Firebase token retrieval failed (${error.javaClass.simpleName}): ${error.message?.take(120)}")
    }.getOrNull() ?: return@withContext
    registerFcmToken(fcmToken)
}

internal suspend fun SyndicApiClient.getProfile(): Result<UserProfile> = withContext(Dispatchers.IO) {
    runCatching {
        val respJson = getJson("/api/profile")
        parseUser(respJson.getJSONObject("profile"))
    }
}

internal suspend fun SyndicApiClient.updateProfile(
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
        parseUser(respJson.getJSONObject("profile")).also(::cacheProfile)
    }
}

/** Menghapus foto profil (set avatar_url = null di server). */
internal suspend fun SyndicApiClient.clearAvatar(): Result<UserProfile> = withContext(Dispatchers.IO) {
    runCatching {
        val payload = JSONObject().apply { put("avatar_url", JSONObject.NULL) }
        val respJson = patchJson("/api/profile", payload)
        parseUser(respJson.getJSONObject("profile"))
    }
}

/** Mengganti daftar pengecualian per-kontak untuk satu field privacy (bio/presence/last_seen). */
internal suspend fun SyndicApiClient.updatePrivacyExceptions(field: String, excludedUserIds: List<String>): Result<Unit> =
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

internal suspend fun SyndicApiClient.lookupPin(pin: String): Result<UserProfile> = withContext(Dispatchers.IO) {
    runCatching {
        val respJson = getJson("/api/pin/lookup/${pin.trim().uppercase()}")
        parseUser(respJson.getJSONObject("user"))
    }
}
