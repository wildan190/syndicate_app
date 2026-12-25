package com.jetamp.syndicate_app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jetamp.syndicate_app.data.FeedItem
import com.jetamp.syndicate_app.data.SyndicApiClient
import com.jetamp.syndicate_app.ui.theme.SyndicColors
import com.jetamp.syndicate_app.ui.theme.SyndicShapes

@Composable
fun FeedPostCard(
    api: SyndicApiClient,
    post: FeedItem,
    onLike: () -> Unit,
    onShare: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 6.dp)
            .shadow(3.dp, SyndicShapes.Card)
            .clip(SyndicShapes.Card)
            .background(SyndicColors.PureWhite)
            .border(1.dp, SyndicColors.Border, SyndicShapes.Card)
            .padding(18.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            UserAvatar(
                api = api,
                name = post.authorDisplayName,
                avatarUrl = post.authorAvatarUrl,
                presence = "offline",
                size = 42.dp
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = post.authorDisplayName,
                    color = SyndicColors.PureBlack,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "PIN: ${post.authorPin} • ${formatRelativeTime(post.publishedAt)}",
                    color = SyndicColors.InkMuted,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.5.sp
                )
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        RenderPostContentWithMentions(content = post.content)

        Spacer(modifier = Modifier.height(16.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(SyndicShapes.Pill)
                    .background(if (post.likedByMe) SyndicColors.PureBlack else SyndicColors.SurfaceElevated)
                    .clickable(onClick = onLike)
                    .padding(vertical = 11.dp, horizontal = 14.dp),
                contentAlignment = Alignment.Center
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SyndicHeartIcon(
                        filled = post.likedByMe,
                        color = if (post.likedByMe) SyndicColors.PureWhite else SyndicColors.PureBlack
                    )
                    Text(
                        text = "SUKA (${post.likesCount})",
                        color = if (post.likedByMe) SyndicColors.PureWhite else SyndicColors.PureBlack,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.sp
                    )
                }
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(SyndicShapes.Pill)
                    .background(SyndicColors.SurfaceElevated)
                    .clickable(onClick = onShare)
                    .padding(vertical = 11.dp, horizontal = 14.dp),
                contentAlignment = Alignment.Center
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SyndicShareRelayIcon(color = SyndicColors.PureBlack)
                    Text(
                        text = "BAGIKAN",
                        color = SyndicColors.PureBlack,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.sp
                    )
                }
            }
        }
    }
}

@Composable
fun RenderPostContentWithMentions(content: String) {
    val words = content.split(" ")
    val annotatedString = buildAnnotatedString {
        words.forEach { word ->
            if (word.startsWith("@") && word.length > 1) {
                pushStyle(
                    SpanStyle(
                        fontWeight = FontWeight.Bold,
                        color = SyndicColors.PureBlack,
                        background = SyndicColors.SurfaceElevated
                    )
                )
                append("$word ")
                pop()
            } else {
                append("$word ")
            }
        }
    }
    Text(
        text = annotatedString,
        color = SyndicColors.PureBlack,
        fontSize = 14.sp,
        lineHeight = 21.sp
    )
}

fun formatRelativeTime(isoTimestamp: String): String {
    if (isoTimestamp.isBlank()) return "Baru saja"
    return runCatching {
        val parser = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", java.util.Locale.US).apply {
            timeZone = java.util.TimeZone.getTimeZone("UTC")
        }
        val date = parser.parse(isoTimestamp) ?: return isoTimestamp.take(10)
        val diffMs = System.currentTimeMillis() - date.time
        val minutes = diffMs / (1000 * 60)
        val hours = minutes / 60
        val days = hours / 24

        when {
            minutes < 1 -> "Baru saja"
            minutes < 60 -> "${minutes}m"
            hours < 24 -> "${hours}j"
            days < 30 -> "${days}h"
            else -> isoTimestamp.take(10)
        }
    }.getOrDefault(isoTimestamp.take(10))
}
