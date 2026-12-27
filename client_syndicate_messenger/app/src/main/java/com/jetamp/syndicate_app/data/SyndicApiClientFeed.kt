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

internal suspend fun SyndicApiClient.listFeed(): Result<List<FeedItem>> = withContext(Dispatchers.IO) {
    runCatching {
        val respJson = getJson("/api/feed")
        val arr = respJson.getJSONArray("feed")
        val feed = List(arr.length()) { i ->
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
        localStore.replaceServerFeed(feed)
        feed
    }
}

internal suspend fun SyndicApiClient.toggleFeedLike(postId: String): Result<LikeResult> =
    withContext(Dispatchers.IO) {
        runCatching {
            val respJson = postJson("/api/feed/$postId/like", JSONObject(), authenticated = true)
            LikeResult(
                liked = respJson.getBoolean("liked"),
                likesCount = respJson.getInt("likes_count")
            ).also { localStore.updateFeedLike(postId, it.liked, it.likesCount) }
        }
    }

internal suspend fun SyndicApiClient.publishFeed(content: String): Result<Unit> = withContext(Dispatchers.IO) {
    runCatching {
        val payload = JSONObject().apply { put("content", content) }
        postJson("/api/feed", payload, authenticated = true)
        listFeed().getOrThrow()
        Unit
    }
}
