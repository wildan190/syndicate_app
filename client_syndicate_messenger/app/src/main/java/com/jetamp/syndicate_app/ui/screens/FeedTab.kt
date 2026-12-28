package com.jetamp.syndicate_app.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jetamp.syndicate_app.data.CircleItem
import com.jetamp.syndicate_app.data.ContactItem
import com.jetamp.syndicate_app.data.FeedItem
import com.jetamp.syndicate_app.data.StoryGroup
import com.jetamp.syndicate_app.data.StoryItem
import com.jetamp.syndicate_app.data.SyndicApiClient
import com.jetamp.syndicate_app.data.UserProfile
import com.jetamp.syndicate_app.data.cacheStories
import com.jetamp.syndicate_app.data.cachedStories
import com.jetamp.syndicate_app.data.listContacts
import com.jetamp.syndicate_app.data.listFeed
import com.jetamp.syndicate_app.data.listStories
import com.jetamp.syndicate_app.data.markStoryViewed
import com.jetamp.syndicate_app.data.publishStory
import com.jetamp.syndicate_app.data.toggleFeedLike
import com.jetamp.syndicate_app.data.uploadMedia
import com.jetamp.syndicate_app.ui.components.FeedCreatorBox
import com.jetamp.syndicate_app.ui.components.FeedPostCard
import com.jetamp.syndicate_app.ui.components.FeedShareDialog
import com.jetamp.syndicate_app.ui.components.StoryComposerDialog
import com.jetamp.syndicate_app.ui.components.StoryRail
import com.jetamp.syndicate_app.ui.components.StoryViewerDialog
import com.jetamp.syndicate_app.ui.theme.SyndicColors
import com.jetamp.syndicate_app.ui.theme.SyndicSectionHeader
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

@Composable
fun FeedTab(
    api: SyndicApiClient,
    currentUser: UserProfile,
    feed: List<FeedItem>,
    acceptedContacts: List<ContactItem>,
    isLoaded: Boolean,
    onFeedUpdated: (List<FeedItem>, List<ContactItem>) -> Unit,
    onOpenDirectChat: (CircleItem, String?) -> Unit
) {
    val scope = rememberCoroutineScope()
    var feedList by remember(feed) {
        mutableStateOf(feed.ifEmpty { api.localStore.getFeed() })
    }
    var contactsList by remember(acceptedContacts) {
        mutableStateOf(acceptedContacts.ifEmpty { api.localStore.getCachedContacts().filter { it.status == "accepted" } })
    }
    var draft by remember { mutableStateOf("") }
    var sharingPost by remember { mutableStateOf<FeedItem?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var storyGroups by remember(currentUser.id) { mutableStateOf(api.cachedStories(currentUser.id)) }
    var showStoryComposer by remember { mutableStateOf(false) }
    var viewingStory by remember { mutableStateOf<StoryGroup?>(null) }
    var storySending by remember { mutableStateOf(false) }
    var storyMediaUri by remember { mutableStateOf<Uri?>(null) }
    var selectedPage by remember { mutableIntStateOf(0) }
    val storyPhotoPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        storyMediaUri = uri
    }

    fun refresh() {
        scope.launch {
            val cached = api.localStore.getFeed()
            if (cached.isNotEmpty() && feedList.isEmpty()) {
                feedList = cached
            }

            api.listFeed()
                .onSuccess {
                    feedList = it
                    api.localStore.upsertFeed(it)
                    error = null
                }
                .onFailure {
                    if (feedList.isEmpty()) {
                        feedList = api.localStore.getFeed()
                    }
                    error = it.message
                }
            api.listContacts().onSuccess { contacts ->
                contactsList = contacts.filter { it.status == "accepted" }
            }
            onFeedUpdated(feedList, contactsList)
        }
    }

    LaunchedEffect(Unit) {
        feedList = api.localStore.getFeed()
        contactsList = api.localStore.getCachedContacts().filter { it.status == "accepted" }
        if (isLoaded || feed.isNotEmpty()) onFeedUpdated(feedList, contactsList)
    }

    LaunchedEffect(api, currentUser.id) {
        api.listStories(currentUser.id).onSuccess { storyGroups = it }
    }

    LaunchedEffect(api) {
        api.localStore.changes.collect {
            feedList = api.localStore.getFeed()
        }
    }

    if (sharingPost != null) {
        FeedShareDialog(
            api = api,
            currentUser = currentUser,
            post = sharingPost!!,
            contactsList = contactsList,
            onDismiss = { sharingPost = null },
            onOpenDirectChat = { circle -> onOpenDirectChat(circle, null) },
            onError = { error = it }
        )
    }

    if (showStoryComposer) {
        StoryComposerDialog(
            onDismiss = { showStoryComposer = false },
            isSending = storySending,
            attachmentName = storyMediaUri?.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() },
            onPickPhoto = { storyPhotoPicker.launch("image/*") },
            onPublish = { content ->
                storySending = true
                val now = java.time.Instant.now()
                val optimistic = StoryItem(
                    id = "local_story_${java.util.UUID.randomUUID()}",
                    content = content,
                    mediaUrl = null,
                    mediaType = null,
                    publishedAt = now.toString(),
                    expiresAt = now.plusSeconds(24 * 60 * 60).toString(),
                    viewedByMe = true,
                    viewsCount = 0
                )
                val ownGroup = storyGroups.firstOrNull { it.author.id == currentUser.id }
                val updatedGroups = if (ownGroup == null) {
                    listOf(
                        StoryGroup(
                            author = com.jetamp.syndicate_app.data.StoryUser(
                                currentUser.id, currentUser.pin, currentUser.displayName, currentUser.avatarUrl
                            ),
                            stories = listOf(optimistic),
                            unseenCount = 0,
                            latestAt = now.toString(),
                            isMe = true
                        )
                    ) + storyGroups
                } else {
                    storyGroups.map { group ->
                        if (group.author.id == currentUser.id) group.copy(
                            stories = group.stories + optimistic,
                            latestAt = now.toString()
                        ) else group
                    }
                }
                storyGroups = updatedGroups
                api.cacheStories(currentUser.id, updatedGroups)
                showStoryComposer = false
                scope.launch {
                    var pendingFilePath: String? = null
                    var pendingFileName: String? = null
                    var pendingMimeType: String? = null
                    runCatching {
                        var mediaUrl: String? = null
                        var mediaType: String? = null
                        storyMediaUri?.let { uri ->
                            val (cached, name, mimeType) = withContext(Dispatchers.IO) {
                                api.localStore.cacheFileFromUri(uri, "story-photo")
                            }
                            require(mimeType.startsWith("image/")) { "Pilih file foto untuk story." }
                            val plainCopy = withContext(Dispatchers.IO) {
                                java.io.File(api.appContext.cacheDir, "story_${java.util.UUID.randomUUID()}_$name").also { target ->
                                    cached.copyTo(target, overwrite = true)
                                }
                            }
                            pendingFilePath = plainCopy.absolutePath
                            pendingFileName = name
                            pendingMimeType = mimeType
                            val uploaded = api.uploadMedia(plainCopy, name, mimeType).getOrThrow()
                            mediaUrl = uploaded.mediaUrl
                            mediaType = "image"
                        }
                        api.publishStory(content, mediaUrl, mediaType).getOrThrow()
                    }
                        .onSuccess {
                            storyMediaUri = null
                            api.listStories(currentUser.id).onSuccess {
                                storyGroups = it
                                api.cacheStories(currentUser.id, it)
                            }
                            error = null
                        }
                        .onFailure {
                            api.localStore.enqueueOperation(
                                "story_publish",
                                JSONObject().put("content", content).put("local_id", optimistic.id).apply {
                                    pendingFilePath?.let { put("local_path", it) }
                                    pendingFileName?.let { put("file_name", it) }
                                    pendingMimeType?.let { put("mime_type", it) }
                                },
                                "story_publish_${optimistic.id}"
                            )
                            error = "Story disimpan lokal dan akan disinkronkan saat online."
                        }
                    storySending = false
                }
            }
        )
    }

    viewingStory?.let { group ->
        StoryViewerDialog(
            api = api,
            group = group,
            onDismiss = { viewingStory = null },
            onViewed = { storyId ->
                val updated = storyGroups.map { item ->
                    if (item.author.id != group.author.id) item else item.copy(
                        stories = item.stories.map { story -> if (story.id == storyId) story.copy(viewedByMe = true) else story },
                        unseenCount = (item.unseenCount - if (item.stories.firstOrNull { it.id == storyId }?.viewedByMe == false) 1 else 0).coerceAtLeast(0)
                    )
                }
                storyGroups = updated
                api.cacheStories(currentUser.id, updated)
                scope.launch { api.markStoryViewed(storyId) }
            }
        )
    }

    val listState = rememberLazyListState()

    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Transparent),
        contentPadding = PaddingValues(top = 14.dp, bottom = 108.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth().background(SyndicColors.GlassStrong).padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                listOf("MOMEN", "FEED").forEachIndexed { index, label ->
                    Column(
                        modifier = Modifier.weight(1f).clickable { selectedPage = index }.padding(vertical = 15.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(label, color = if (selectedPage == index) SyndicColors.Ice else SyndicColors.InkMuted, fontSize = 13.sp)
                        Spacer(Modifier.height(11.dp))
                        Box(Modifier.fillMaxWidth().height(2.dp).background(if (selectedPage == index) SyndicColors.Accent else Color.Transparent))
                    }
                }
            }
        }
        if (selectedPage == 0) item {
            StoryRail(
                api = api,
                currentUser = currentUser,
                groups = storyGroups,
                onNewStory = { showStoryComposer = true },
                onOpenStory = { viewingStory = it }
            )
        }
        if (selectedPage == 0) item {
            FeedCreatorBox(
                api = api,
                currentUser = currentUser,
                contactsList = contactsList,
                draft = draft,
                onDraftChange = { draft = it.take(250) },
                errorMsg = error,
                onPublish = {
                    val content = draft.trim()
                    if (content.isEmpty()) return@FeedCreatorBox
                    val localId = "local_feed_${java.util.UUID.randomUUID()}"
                    val optimistic = FeedItem(
                        id = localId,
                        authorId = currentUser.id,
                        authorPin = currentUser.pin,
                        authorDisplayName = currentUser.displayName,
                        authorAvatarUrl = currentUser.avatarUrl,
                        content = content,
                        mediaUrl = null,
                        publishedAt = java.time.Instant.now().toString()
                    )
                    api.localStore.upsertFeed(listOf(optimistic))
                    feedList = api.localStore.getFeed()
                    api.localStore.enqueueOperation(
                        "feed_publish",
                        JSONObject().put("content", content).put("local_id", localId),
                        "feed_publish_$localId"
                    )
                    draft = ""
                    error = "Momen tersimpan lokal · sinkronisasi berjalan"
                }
            )
        }

        if (feedList.isEmpty()) {
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(40.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "BELUM ADA MOMEN DIBAGIKAN.",
                        color = SyndicColors.InkSubtle,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp
                    )
                }
            }
        } else {
            items(feedList, key = { it.id }, contentType = { "feed_post" }) { post ->
                FeedPostCard(
                    api = api,
                    post = post,
                    onLike = {
                        scope.launch {
                            val desiredLiked = !feedList.firstOrNull { it.id == post.id }?.likedByMe.orFalse()
                            api.localStore.updateFeedLike(post.id, desiredLiked)
                            feedList = api.localStore.getFeed()
                            api.localStore.enqueueOperation(
                                "feed_like",
                                JSONObject().put("post_id", post.id).put("liked", desiredLiked),
                                "feed_like_${post.id}"
                            )
                        }
                    },
                    onShare = { sharingPost = post }
                )
            }
        }
    }
}

private fun Boolean?.orFalse(): Boolean = this ?: false
