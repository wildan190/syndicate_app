package com.jetamp.syndicate_app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.jetamp.syndicate_app.data.MessageItem
import com.jetamp.syndicate_app.data.SyndicApiClient
import com.jetamp.syndicate_app.ui.theme.SyndicColors
import com.jetamp.syndicate_app.ui.theme.SyndicShapes
import java.io.File

@Composable
internal fun ReplyThreadDialog(
    api: SyndicApiClient,
    root: MessageItem?,
    messages: List<MessageItem>,
    currentUserId: String,
    peerName: String?,
    onDismiss: () -> Unit,
    onReply: (MessageItem) -> Unit,
    onLongPress: (MessageItem) -> Unit,
    onMediaCached: () -> Unit,
    onError: (String) -> Unit,
    onRetry: (MessageItem) -> Unit,
    onResendImage: (File) -> Unit,
    onQuotedClick: (String) -> Unit
) {
    val replies = root?.let { parent ->
        messages.filter { message -> replyParentId(message.body) == parent.id }
    }.orEmpty()

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp, vertical = 26.dp)
                .clip(SyndicShapes.Sheet)
                .background(SyndicColors.Canvas)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 16.dp, top = 16.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Percakapan balasan", color = SyndicColors.Ice, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                    Text(
                        "${replies.size} ${if (replies.size == 1) "balasan" else "balasan"}",
                        color = SyndicColors.MutedIce,
                        fontSize = 12.sp
                    )
                }
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "Tutup percakapan balasan",
                    tint = SyndicColors.Ice,
                    modifier = Modifier.size(34.dp).clip(CircleShape).background(SyndicColors.SurfaceElevated)
                        .padding(7.dp).clickable(onClick = onDismiss)
                )
            }
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 18.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                item(key = "thread-root") {
                    Text("PESAN YANG DIBALAS", color = SyndicColors.MutedIce, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 8.dp, bottom = 4.dp))
                    if (root == null) {
                        Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                            Text("Pesan asal tidak tersedia", color = SyndicColors.MutedIce, fontSize = 13.sp)
                        }
                    } else {
                        ThreadBubble(
                            api = api, message = root, currentUserId = currentUserId, peerName = peerName,
                            onReply = onReply, onLongPress = onLongPress, onMediaCached = onMediaCached,
                            onError = onError, onRetry = onRetry, onResendImage = onResendImage,
                            onQuotedClick = onQuotedClick
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Text("BALASAN", color = SyndicColors.MutedIce, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 8.dp, bottom = 4.dp))
                }
                items(replies, key = { it.id }) { message ->
                    ThreadBubble(
                        api = api, message = message, currentUserId = currentUserId, peerName = peerName,
                        onReply = onReply, onLongPress = onLongPress, onMediaCached = onMediaCached,
                        onError = onError, onRetry = onRetry, onResendImage = onResendImage,
                        onQuotedClick = onQuotedClick
                    )
                }
                if (replies.isEmpty()) {
                    item(key = "thread-empty") {
                        Text("Belum ada balasan lain di percakapan ini.", color = SyndicColors.MutedIce, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun ThreadBubble(
    api: SyndicApiClient,
    message: MessageItem,
    currentUserId: String,
    peerName: String?,
    onReply: (MessageItem) -> Unit,
    onLongPress: (MessageItem) -> Unit,
    onMediaCached: () -> Unit,
    onError: (String) -> Unit,
    onRetry: (MessageItem) -> Unit,
    onResendImage: (File) -> Unit,
    onQuotedClick: (String) -> Unit
) {
    ModernMessageBubble(
        api = api,
        message = message,
        isMine = message.senderId == currentUserId,
        currentUserId = currentUserId,
        peerName = peerName,
        onReply = { onReply(message) },
        onLongPress = { onLongPress(message) },
        onMediaCached = onMediaCached,
        onError = onError,
        onRetry = onRetry,
        onResendImage = onResendImage,
        onQuotedClick = onQuotedClick
    )
}

private fun replyParentId(body: String): String? =
    if (body.startsWith("[Balas ke:")) {
        body.substringAfter("[Balas ke:").substringBefore("]").substringBefore('|').trim().takeIf(String::isNotEmpty)
    } else null

