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

internal suspend fun SyndicApiClient.requestContact(pin: String): Result<Unit> = withContext(Dispatchers.IO) {
    runCatching {
        val payload = JSONObject().apply { put("pin", pin.trim().uppercase()) }
        postJson("/api/contacts/request", payload, authenticated = true)
        Unit
    }
}

internal suspend fun SyndicApiClient.acceptContact(contactId: String): Result<Unit> = withContext(Dispatchers.IO) {
    runCatching {
        postJson("/api/contacts/$contactId/accept", JSONObject(), authenticated = true)
        Unit
    }
}

internal suspend fun SyndicApiClient.listContacts(): Result<List<ContactItem>> = withContext(Dispatchers.IO) {
    runCatching {
        val respJson = getJson("/api/contacts")
        val arr = respJson.getJSONArray("contacts")
        val contacts = List(arr.length()) { i ->
            val c = arr.getJSONObject(i)
            val req = c.getJSONObject("requester")
            val rec = c.getJSONObject("recipient")
            ContactItem(
                id = c.getString("id"),
                status = c.getString("status"),
                acceptedAt = c.optString("accepted_at").takeIf { it.isNotEmpty() && it != "null" },
                blockedById = c.optString("blocked_by_id").takeIf { it.isNotEmpty() && it != "null" },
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
        localStore.cacheContacts(contacts)
        contacts
    }
}

internal suspend fun SyndicApiClient.deleteContact(contactId: String): Result<Unit> =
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

internal suspend fun SyndicApiClient.blockContact(contactId: String): Result<Unit> =
    withContext(Dispatchers.IO) {
        runCatching {
            postJson("/api/contacts/$contactId/block", JSONObject(), authenticated = true)
            Unit
        }
    }

internal suspend fun SyndicApiClient.unblockContact(contactId: String): Result<Unit> =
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
