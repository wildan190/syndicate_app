package com.jetamp.syndicate_app.ui.components

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Image
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.jetamp.syndicate_app.data.StoryGroup
import com.jetamp.syndicate_app.data.StoryItem
import com.jetamp.syndicate_app.data.SyndicApiClient
import com.jetamp.syndicate_app.data.UserProfile
import com.jetamp.syndicate_app.data.downloadStoryImage
import com.jetamp.syndicate_app.ui.theme.SyndicColors
import com.jetamp.syndicate_app.ui.theme.SyndicShapes

@Composable
fun StoryRail(
    api: SyndicApiClient,
    currentUser: UserProfile,
    groups: List<StoryGroup>,
    onNewStory: () -> Unit,
    onOpenStory: (StoryGroup) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            item(key = "new_story") {
                Column(
                    modifier = Modifier.width(68.dp).clickable(onClick = onNewStory),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .size(62.dp)
                            .clip(CircleShape)
                            .background(SyndicColors.SurfaceElevated),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.Add, contentDescription = "Buat story", tint = SyndicColors.Ice)
                    }
                    Spacer(Modifier.height(7.dp))
                    Text("Momen Baru", color = SyndicColors.Ice, fontSize = 11.sp, maxLines = 1)
                }
            }
            items(groups, key = { it.author.id }) { group ->
                Column(
                    modifier = Modifier.width(68.dp).clickable { onOpenStory(group) },
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Box(
                            modifier = Modifier
                                .size(68.dp)
                                .clip(CircleShape)
                                .background(if (group.unseenCount > 0) SyndicColors.Accent else SyndicColors.InkSubtle)
                        )
                        UserAvatar(
                            api = api,
                            name = group.author.displayName,
                            avatarUrl = group.author.avatarUrl,
                            presence = "offline",
                            size = 60.dp
                        )
                    }
                    Spacer(Modifier.height(5.dp))
                    Text(
                        text = if (group.isMe) "Anda" else group.author.displayName,
                        color = SyndicColors.Ice,
                        fontSize = 11.sp,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
fun StoryComposerDialog(
    onDismiss: () -> Unit,
    onPublish: (String) -> Unit,
    onPickPhoto: () -> Unit,
    attachmentName: String?,
    isSending: Boolean
) {
    var draft by remember { mutableStateOf("") }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 22.dp)
                .clip(SyndicShapes.Sheet)
                .background(SyndicColors.GlassStrong)
                .padding(20.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Buat story", color = SyndicColors.Ice, fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.weight(1f))
                Icon(Icons.Default.Close, contentDescription = "Tutup", tint = SyndicColors.MutedIce, modifier = Modifier.clickable(onClick = onDismiss).padding(4.dp))
            }
            Spacer(Modifier.height(16.dp))
            BasicTextField(
                value = draft,
                onValueChange = { draft = it.take(250) },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 120.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(SyndicColors.SurfaceElevated)
                    .padding(16.dp),
                textStyle = androidx.compose.ui.text.TextStyle(color = SyndicColors.Ice, fontSize = 16.sp),
                cursorBrush = SolidColor(SyndicColors.Accent),
                decorationBox = { inner ->
                    Box {
                        if (draft.isEmpty()) Text("Apa yang ingin kamu bagikan?", color = SyndicColors.InkMuted, fontSize = 15.sp)
                        inner()
                    }
                }
            )
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .background(SyndicColors.SurfaceElevated)
                    .clickable(onClick = onPickPhoto)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Default.Image, contentDescription = "Pilih foto", tint = SyndicColors.MutedIce, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(attachmentName ?: "Tambah foto", color = SyndicColors.MutedIce, fontSize = 12.sp, maxLines = 1)
            }
            Spacer(Modifier.height(8.dp))
            Text("${draft.length} / 250 · story hilang setelah 24 jam", color = SyndicColors.InkMuted, fontSize = 11.sp)
            Spacer(Modifier.height(16.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(if ((draft.isNotBlank() || attachmentName != null) && !isSending) SyndicColors.Accent else SyndicColors.SurfaceElevated)
                    .clickable(enabled = (draft.isNotBlank() || attachmentName != null) && !isSending) { onPublish(draft.trim()) }
                    .padding(vertical = 14.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(if (isSending) "MENGIRIM..." else "BAGIKAN STORY", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
            }
        }
    }
}

@Composable
fun StoryViewerDialog(
    api: SyndicApiClient,
    group: StoryGroup,
    onDismiss: () -> Unit,
    onViewed: (String) -> Unit
) {
    var storyIndex by remember(group.author.id) { mutableIntStateOf(0) }
    if (group.stories.isEmpty()) {
        LaunchedEffect(group.author.id) { onDismiss() }
        return
    }
    val story = group.stories.getOrNull(storyIndex) ?: group.stories.last()
    var storyBitmap by remember(story.id) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(story.id) { if (!story.viewedByMe) onViewed(story.id) }
    LaunchedEffect(story.mediaUrl) {
        story.mediaUrl?.let { url ->
            api.downloadStoryImage(url).onSuccess { file ->
                storyBitmap = BitmapFactory.decodeFile(file.absolutePath)?.asImageBitmap()
            }
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(8.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(Color(0xFF081322))
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                UserAvatar(api, group.author.displayName, group.author.avatarUrl, "offline", 38.dp)
                Spacer(Modifier.width(10.dp))
                Text(group.author.displayName, color = Color.White, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                Icon(Icons.Default.Close, contentDescription = "Tutup", tint = Color.White, modifier = Modifier.clickable(onClick = onDismiss).padding(5.dp))
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clickable {
                        if (storyIndex + 1 < group.stories.size) storyIndex++ else onDismiss()
                    },
                contentAlignment = Alignment.Center
            ) {
                StoryContent(story, storyBitmap)
            }
            Text("Ketuk untuk lanjut", color = SyndicColors.InkMuted, fontSize = 11.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(12.dp))
        }
    }
}

@Composable
private fun StoryContent(story: StoryItem, image: ImageBitmap?) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        if (image != null) {
            Image(
                bitmap = image,
                contentDescription = "Foto story",
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxWidth().weight(1f).padding(12.dp)
            )
        }
        if (story.content.isNotBlank()) {
            Text(
                text = story.content,
                color = Color.White,
                fontSize = 27.sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 28.dp, vertical = 18.dp)
            )
        } else if (image == null) {
            Text("Memuat foto...", color = SyndicColors.InkMuted, fontSize = 15.sp)
        }
    }
}
