package com.jetamp.syndicate_app.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jetamp.syndicate_app.data.CircleItem
import com.jetamp.syndicate_app.data.ContactUser
import com.jetamp.syndicate_app.data.MessageItem
import com.jetamp.syndicate_app.data.SyndicApiClient
import com.jetamp.syndicate_app.ui.theme.SyndicColors
import com.jetamp.syndicate_app.ui.theme.SyndicShapes
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SwipeableCircleRow(
    api: SyndicApiClient,
    circle: CircleItem,
    currentUserId: String,
    peerUser: ContactUser?,
    lastMessage: MessageItem?,
    hasUnread: Boolean,
    onOpen: () -> Unit,
    onPin: () -> Unit,
    onArchive: () -> Unit,
    onDelete: () -> Unit,
    onPreviewStart: () -> Unit = {},
    onPreviewEnd: () -> Unit = {}
) {
    val scope = rememberCoroutineScope()
    val actionWidthPx = with(LocalDensity.current) { 176.dp.toPx() }
    var offsetX by remember(circle.id) { mutableFloatStateOf(0f) }
    val animatedOffsetX by animateFloatAsState(
        targetValue = offsetX,
        animationSpec = spring(
            stiffness = Spring.StiffnessMediumLow,
            dampingRatio = Spring.DampingRatioNoBouncy
        ),
        label = "swipe_row_offset"
    )

    val isDirect = circle.kind == "direct" || circle.memberCount <= 2
    val titleName = peerUser?.displayName ?: circle.name
    val avatarUrl = peerUser?.avatarUrl
    val presence = peerUser?.presence ?: "offline"

    val isPingPreview = lastMessage?.kind == "ping"
    val lastMsgText = when {
        lastMessage == null -> "Belum ada pesan"
        lastMessage.kind == "ping" -> "PING!!!"
        lastMessage.kind == "media" -> "[Media: ${lastMessage.fileName ?: lastMessage.body}]"
        else -> lastMessage.body
    }
    val timeLabel = lastMessage?.insertedAt?.let { formatTimestamp(it) }.orEmpty()

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .background(SyndicColors.GlassStrong)
    ) {
        // Aksi tersembunyi di bawah baris — hanya muncul saat digeser.
        // Tidak ada tombol PIN/ARSIP/HAPUS yang terlihat tanpa swipe.
        Row(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .width(176.dp)
                .fillMaxHeight()
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .background(Color(0xFF1B7783))
                    .combinedClickable(onClick = {
                        offsetX = 0f
                        onArchive()
                    }),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Icon(Icons.Default.Archive, null, tint = Color.White, modifier = Modifier.size(18.dp))
                    Text(if (circle.isArchived) "PULIHKAN" else "ARSIP", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .background(Color(0xFFB23F55))
                    .combinedClickable(onClick = {
                        offsetX = 0f
                        onDelete()
                    }),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Icon(Icons.Default.Delete, null, tint = Color.White, modifier = Modifier.size(18.dp))
                    Text("HAPUS", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        Row(
            modifier = Modifier
                .offset { IntOffset(animatedOffsetX.roundToInt(), 0) }
                .fillMaxWidth()
                .background(if (hasUnread) Color(0xFF1B344E) else Color(0xFF101D30))
                .pointerInput(circle.id) {
                    detectHorizontalDragGestures(
                        onDragEnd = {
                            offsetX = if (offsetX < -actionWidthPx * 0.4f) -actionWidthPx else 0f
                        },
                        onHorizontalDrag = { _, dragAmount ->
                            offsetX = (offsetX + dragAmount).coerceIn(-actionWidthPx, 0f)
                        }
                    )
                }
                .combinedClickable(
                    onLongClick = {
                        onPreviewStart()
                        scope.launch {
                            kotlinx.coroutines.delay(400)
                            onPreviewEnd()
                        }
                    },
                    onClick = {
                        if (offsetX < 0f) {
                            offsetX = 0f
                        } else {
                            onOpen()
                        }
                    }
                )
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            UserAvatar(
                api = api,
                name = titleName,
                avatarUrl = avatarUrl,
                presence = presence,
                size = 46.dp
            )
            Spacer(modifier = Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = titleName,
                            color = SyndicColors.Ice,
                            fontWeight = if (hasUnread) FontWeight.Black else FontWeight.SemiBold,
                            fontSize = 15.sp,
                            maxLines = 1
                        )
                        if (circle.isPinned) {
                            Spacer(modifier = Modifier.width(6.dp))
                            Box(
                                modifier = Modifier
                                    .background(SyndicColors.Accent, SyndicShapes.Pill)
                                    .padding(horizontal = 7.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = "PINNED",
                                    color = SyndicColors.PureWhite,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 8.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                    if (timeLabel.isNotEmpty()) {
                        Text(
                            text = timeLabel,
                            color = if (hasUnread) SyndicColors.Ice else SyndicColors.MutedIce,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            fontWeight = if (hasUnread) FontWeight.Bold else FontWeight.Normal
                        )
                    }
                }
                Spacer(modifier = Modifier.height(3.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(modifier = Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                        if (lastMessage?.senderId == currentUserId) {
                            ReadStatusIndicator(
                                message = lastMessage,
                                modifier = Modifier.padding(end = 5.dp)
                            )
                        }
                        Text(
                            text = lastMsgText,
                            color = when {
                                isPingPreview -> Color(0xFFDC2626)
                                hasUnread -> SyndicColors.Ice
                                else -> SyndicColors.MutedIce
                            },
                            fontWeight = if (hasUnread || isPingPreview) FontWeight.Bold else FontWeight.Normal,
                            fontSize = 13.sp,
                            maxLines = 1
                        )
                    }

                    if (!isDirect) {
                        Box(
                            modifier = Modifier
                                .background(SyndicColors.Glass, SyndicShapes.Pill)
                                .padding(horizontal = 7.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = "${circle.memberCount} MBR",
                                color = SyndicColors.Ice,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }
    }
}
