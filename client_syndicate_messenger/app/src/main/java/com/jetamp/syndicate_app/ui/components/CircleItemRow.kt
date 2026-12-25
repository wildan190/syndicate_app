package com.jetamp.syndicate_app.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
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

@Composable
fun SwipeableCircleRow(
    api: SyndicApiClient,
    circle: CircleItem,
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
    val actionWidthPx = with(LocalDensity.current) { 216.dp.toPx() }
    var offsetX by remember(circle.id) { mutableFloatStateOf(0f) }
    val animatedOffsetX by animateFloatAsState(
        targetValue = offsetX,
        animationSpec = spring(
            stiffness = Spring.StiffnessMediumLow,
            dampingRatio = Spring.DampingRatioNoBouncy
        ),
        label = "swipe_row_offset"
    )

    // Feedback tekan ("tap hover"): baris sedikit mengecil & diredupkan saat ditekan,
    // lalu kembali normal saat dilepas. Karena baris memakai pointerInput mentah
    // (bukan clickable), status tekan dilacak manual lewat [isPressed].
    var isPressed by remember(circle.id) { mutableStateOf(false) }
    val pressScale by animateFloatAsState(
        targetValue = if (isPressed) 0.97f else 1f,
        animationSpec = spring(
            stiffness = Spring.StiffnessMedium,
            dampingRatio = Spring.DampingRatioNoBouncy
        ),
        label = "row_press_scale"
    )
    val pressAlpha by animateFloatAsState(
        targetValue = if (isPressed) 0.72f else 1f,
        animationSpec = spring(
            stiffness = Spring.StiffnessMedium,
            dampingRatio = Spring.DampingRatioNoBouncy
        ),
        label = "row_press_alpha"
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
            .background(SyndicColors.SurfaceElevated)
    ) {
        Row(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .width(216.dp)
                .fillMaxHeight()
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .background(SyndicColors.SurfaceElevated)
                    .clickable {
                        offsetX = 0f
                        onPin()
                    },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (circle.isPinned) "UNPIN" else "PIN",
                    color = SyndicColors.PureBlack,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .background(SyndicColors.InkMuted)
                    .clickable {
                        offsetX = 0f
                        onArchive()
                    },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (circle.isArchived) "AKTIF" else "ARSIP",
                    color = SyndicColors.PureWhite,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .background(SyndicColors.PureBlack)
                    .clickable {
                        offsetX = 0f
                        onDelete()
                    },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "HAPUS",
                    color = SyndicColors.PureWhite,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        Row(
            modifier = Modifier
                .offset { IntOffset(animatedOffsetX.roundToInt(), 0) }
                .graphicsLayer {
                    scaleX = pressScale
                    scaleY = pressScale
                    alpha = pressAlpha
                }
                .fillMaxWidth()
                .background(if (hasUnread) Color(0xFFFAFAFA) else SyndicColors.PureWhite)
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
                .pointerInput(circle.id) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        isPressed = true
                        var longPressed = false
                        val longPressJob = scope.launch {
                            kotlinx.coroutines.delay(350)
                            longPressed = true
                            isPressed = false
                            onPreviewStart()
                        }
                        val up = waitForUpOrCancellation()
                        longPressJob.cancel()
                        isPressed = false
                        if (longPressed) {
                            onPreviewEnd()
                        } else if (up != null && down.id == up.id) {
                            if (offsetX < 0f) {
                                offsetX = 0f
                            } else {
                                onOpen()
                            }
                        }
                    }
                }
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
                            color = SyndicColors.PureBlack,
                            fontWeight = if (hasUnread) FontWeight.Black else FontWeight.SemiBold,
                            fontSize = 15.sp,
                            maxLines = 1
                        )
                        if (circle.isPinned) {
                            Spacer(modifier = Modifier.width(6.dp))
                            Box(
                                modifier = Modifier
                                    .background(SyndicColors.PureBlack, SyndicShapes.Pill)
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
                            color = if (hasUnread) SyndicColors.PureBlack else SyndicColors.InkSubtle,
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
                    Text(
                        text = lastMsgText,
                        color = when {
                            isPingPreview -> Color(0xFFDC2626)
                            hasUnread -> SyndicColors.PureBlack
                            else -> SyndicColors.InkMuted
                        },
                        fontWeight = if (hasUnread || isPingPreview) FontWeight.Bold else FontWeight.Normal,
                        fontSize = 13.sp,
                        maxLines = 1,
                        modifier = Modifier.weight(1f)
                    )

                    if (!isDirect) {
                        Box(
                            modifier = Modifier
                                .background(SyndicColors.SurfaceElevated, SyndicShapes.Pill)
                                .padding(horizontal = 7.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = "${circle.memberCount} MBR",
                                color = SyndicColors.PureBlack,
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
