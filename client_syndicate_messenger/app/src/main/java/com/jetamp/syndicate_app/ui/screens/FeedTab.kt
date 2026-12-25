package com.jetamp.syndicate_app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jetamp.syndicate_app.data.CircleItem
import com.jetamp.syndicate_app.data.ContactItem
import com.jetamp.syndicate_app.data.FeedItem
import com.jetamp.syndicate_app.data.SyndicApiClient
import com.jetamp.syndicate_app.data.UserProfile
import com.jetamp.syndicate_app.data.listContacts
import com.jetamp.syndicate_app.data.listFeed
import com.jetamp.syndicate_app.data.publishFeed
import com.jetamp.syndicate_app.data.toggleFeedLike
import com.jetamp.syndicate_app.ui.components.FeedCreatorBox
import com.jetamp.syndicate_app.ui.components.FeedPostCard
import com.jetamp.syndicate_app.ui.components.FeedShareDialog
import com.jetamp.syndicate_app.ui.theme.SyndicColors
import com.jetamp.syndicate_app.ui.theme.SyndicSectionHeader
import kotlinx.coroutines.launch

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
    var contactsList by remember(acceptedContacts) { mutableStateOf(acceptedContacts) }
    var draft by remember { mutableStateOf("") }
    var sharingPost by remember { mutableStateOf<FeedItem?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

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
        if (!isLoaded || feed.isEmpty()) {
            refresh()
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

    val listState = rememberLazyListState()

    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .background(SyndicColors.PureWhite),
        contentPadding = PaddingValues(vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        item {
            SyndicSectionHeader(
                title = "Momen",
                trailing = "Feed"
            )
            FeedCreatorBox(
                api = api,
                currentUser = currentUser,
                contactsList = contactsList,
                draft = draft,
                onDraftChange = { draft = it.take(250) },
                errorMsg = error,
                onPublish = {
                    scope.launch {
                        api.publishFeed(draft.trim())
                            .onSuccess {
                                draft = ""
                                refresh()
                            }
                            .onFailure { error = it.message }
                    }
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
                            api.toggleFeedLike(post.id).onSuccess { refresh() }
                        }
                    },
                    onShare = { sharingPost = post }
                )
            }
        }
    }
}
