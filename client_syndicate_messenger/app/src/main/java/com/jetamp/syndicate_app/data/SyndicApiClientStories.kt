package com.jetamp.syndicate_app.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

internal fun SyndicApiClient.cachedStories(userId: String): List<StoryGroup> = runCatching {
    val raw = prefs.getString(storyCacheKey(userId), null) ?: return emptyList()
    parseStoryGroups(JSONArray(raw))
}.getOrDefault(emptyList())

internal fun SyndicApiClient.cacheStories(userId: String, groups: List<StoryGroup>) {
    prefs.edit().putString(storyCacheKey(userId), groups.toJson().toString()).apply()
}

internal suspend fun SyndicApiClient.listStories(userId: String): Result<List<StoryGroup>> =
    withContext(Dispatchers.IO) {
        runCatching {
            val groups = parseStoryGroups(getJson("/api/stories").getJSONArray("moments"))
            cacheStories(userId, groups)
            groups
        }.recoverCatching { error ->
            cachedStories(userId).takeIf { it.isNotEmpty() } ?: throw error
        }
    }

internal suspend fun SyndicApiClient.publishStory(
    content: String,
    mediaUrl: String? = null,
    mediaType: String? = null
): Result<Unit> =
    withContext(Dispatchers.IO) {
        runCatching {
            val payload = JSONObject().put("content", content.take(250))
            mediaUrl?.let { payload.put("media_url", it) }
            mediaType?.let { payload.put("media_type", it) }
            postJson(
                "/api/stories",
                payload,
                authenticated = true
            )
            Unit
        }
    }

internal suspend fun SyndicApiClient.markStoryViewed(storyId: String): Result<Unit> =
    withContext(Dispatchers.IO) {
        runCatching {
            postJson("/api/stories/$storyId/view", JSONObject(), authenticated = true)
            Unit
        }
    }

internal suspend fun SyndicApiClient.downloadStoryImage(mediaUrl: String): Result<File> =
    withContext(Dispatchers.IO) {
        runCatching {
            val url = if (mediaUrl.startsWith("http://") || mediaUrl.startsWith("https://")) {
                mediaUrl
            } else {
                "$baseUrl/${mediaUrl.trimStart('/')}"
            }
            val request = Request.Builder().url(url).get()
            applyAuth(request, authenticated = true)
            http.newCall(request.build()).execute().use { response ->
                check(response.isSuccessful) { "Story image HTTP ${response.code}" }
                val body = response.body ?: error("Story image kosong")
                File(appContext.cacheDir, "story_${mediaUrl.hashCode()}.img").also { file ->
                    body.byteStream().use { input -> file.outputStream().use(input::copyTo) }
                }
            }
        }
    }

private fun storyCacheKey(userId: String) = "stories_cache_$userId"

private fun parseStoryGroups(array: JSONArray): List<StoryGroup> = List(array.length()) { index ->
    val group = array.getJSONObject(index)
    val authorJson = group.getJSONObject("author")
    val storiesJson = group.getJSONArray("stories")
    StoryGroup(
        author = StoryUser(
            id = authorJson.optString("id"),
            pin = authorJson.optString("pin"),
            displayName = authorJson.optString("display_name", "Kontak"),
            avatarUrl = authorJson.optString("avatar_url").takeIf { it.isNotBlank() && it != "null" }
        ),
        stories = List(storiesJson.length()) { storyIndex ->
            val story = storiesJson.getJSONObject(storyIndex)
            StoryItem(
                id = story.optString("id"),
                content = story.optString("content"),
                mediaUrl = story.optString("media_url").takeIf { it.isNotBlank() && it != "null" },
                mediaType = story.optString("media_type").takeIf { it.isNotBlank() && it != "null" },
                publishedAt = story.optString("published_at"),
                expiresAt = story.optString("expires_at"),
                viewedByMe = story.optBoolean("viewed_by_me"),
                viewsCount = story.optInt("views_count")
            )
        },
        unseenCount = group.optInt("unseen_count"),
        latestAt = group.optString("latest_at"),
        isMe = group.optBoolean("is_me")
    )
}

private fun List<StoryGroup>.toJson(): JSONArray = JSONArray().also { groups ->
    forEach { group ->
        groups.put(
            JSONObject()
                .put(
                    "author",
                    JSONObject()
                        .put("id", group.author.id)
                        .put("pin", group.author.pin)
                        .put("display_name", group.author.displayName)
                        .put("avatar_url", group.author.avatarUrl)
                )
                .put("stories", JSONArray().also { stories ->
                    group.stories.forEach { story ->
                        stories.put(
                            JSONObject()
                                .put("id", story.id)
                                .put("content", story.content)
                                .put("media_url", story.mediaUrl)
                                .put("media_type", story.mediaType)
                                .put("published_at", story.publishedAt)
                                .put("expires_at", story.expiresAt)
                                .put("viewed_by_me", story.viewedByMe)
                                .put("views_count", story.viewsCount)
                        )
                    }
                })
                .put("unseen_count", group.unseenCount)
                .put("latest_at", group.latestAt)
                .put("is_me", group.isMe)
        )
    }
}
