package com.jetamp.syndicate_app.ui.components

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jetamp.syndicate_app.data.CircleItem
import com.jetamp.syndicate_app.data.ContactUser
import com.jetamp.syndicate_app.data.SyndicApiClient
import com.jetamp.syndicate_app.ui.theme.SyndicColors
import com.jetamp.syndicate_app.ui.theme.SyndicDivider
import com.jetamp.syndicate_app.ui.theme.SyndicShapes

/** Compact room header with tightly grouped identity and presence. */
@Composable
fun ModernChatHeader(
    api: SyndicApiClient,
    circle: CircleItem,
    peerUser: ContactUser?,
    isPeerTyping: Boolean = false,
    onBack: () -> Unit,
    onSendPing: () -> Unit
) {
    val isDirect = circle.kind == "direct" || circle.memberCount <= 2
    val headerTitle = peerUser?.displayName ?: circle.name
    val avatarUrl = peerUser?.avatarUrl
    // Default aman saat peer belum diketahui: "offline", bukan "online",
    // agar tidak menampilkan status online yang belum tentu benar (privacy).
    val presence = peerUser?.presence ?: "offline"

    val statusText = when {
        isPeerTyping -> "sedang mengetik..."
        !isDirect -> "${circle.memberCount} anggota • Circle"
        presence.equals("online", ignoreCase = true) || presence.equals("available", ignoreCase = true) -> "Online"
        // Status manual (bukan offline) tetap ditampilkan selama peer online;
        // nilai presence efektif dari server sudah "offline" bila socketnya mati.
        presence.equals("busy", ignoreCase = true) -> "Sibuk"
        presence.equals("away", ignoreCase = true) -> "Tidak di tempat"
        presence.equals("brb", ignoreCase = true) -> "Sebentar lagi kembali"
        else -> com.jetamp.syndicate_app.data.SyndicCrypt.formatLastSeen(peerUser?.lastSeenAt)
    }
    val titleStyle = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 18.sp,
        platformStyle = PlatformTextStyle(includeFontPadding = false)
    )
    val statusStyle = TextStyle(
        fontSize = 11.sp,
        lineHeight = 13.sp,
        platformStyle = PlatformTextStyle(includeFontPadding = false)
    )

    Column(modifier = Modifier.fillMaxWidth().background(SyndicColors.PureWhite).statusBarsPadding()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(60.dp)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(SyndicColors.SurfaceElevated)
                    .clickable(onClick = onBack),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Kembali",
                    tint = SyndicColors.PureBlack,
                    modifier = Modifier.size(20.dp)
                )
            }

            Spacer(modifier = Modifier.width(10.dp))

            UserAvatar(
                api = api,
                name = headerTitle,
                avatarUrl = avatarUrl,
                presence = presence,
                size = 42.dp
            )

            Spacer(modifier = Modifier.width(10.dp))

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = headerTitle,
                        color = SyndicColors.PureBlack,
                        style = titleStyle,
                        maxLines = 1,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (!isDirect) {
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "${circle.memberCount} MBR",
                            color = SyndicColors.InkMuted,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 8.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                    }
                }
                Text(
                    text = statusText,
                    color = if (isPeerTyping) SyndicColors.PureBlack else SyndicColors.InkMuted,
                    style = statusStyle,
                    maxLines = 1
                )
            }

            Spacer(modifier = Modifier.width(8.dp))

            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(SyndicColors.SurfaceElevated)
                    .clickable(onClick = onSendPing),
                contentAlignment = Alignment.Center
            ) {
                SyndicConciergeBellIcon(
                    color = SyndicColors.PureBlack,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
        SyndicDivider()
    }
}

/**
 * Animated 3-dot typing indicator bubble matching BBM sharp luxury monochrome styling.
 */
@Composable
fun TypingIndicatorBubble(name: String) {
    val infiniteTransition = rememberInfiniteTransition(label = "typing_dots")
    val dot1Alpha by infiniteTransition.animateFloat(
        initialValue = 0.2f, targetValue = 1.0f,
        animationSpec = infiniteRepeatable(animation = keyframes { durationMillis = 1000; 0.2f at 0; 1.0f at 300; 0.2f at 600 }, repeatMode = RepeatMode.Restart),
        label = "dot1"
    )
    val dot2Alpha by infiniteTransition.animateFloat(
        initialValue = 0.2f, targetValue = 1.0f,
        animationSpec = infiniteRepeatable(animation = keyframes { durationMillis = 1000; 0.2f at 200; 1.0f at 500; 0.2f at 800 }, repeatMode = RepeatMode.Restart),
        label = "dot2"
    )
    val dot3Alpha by infiniteTransition.animateFloat(
        initialValue = 0.2f, targetValue = 1.0f,
        animationSpec = infiniteRepeatable(animation = keyframes { durationMillis = 1000; 0.2f at 400; 1.0f at 700; 0.2f at 1000 }, repeatMode = RepeatMode.Restart),
        label = "dot3"
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Start
    ) {
        Box(
            modifier = Modifier
                .background(Color(0xB9223448), SyndicShapes.Bubble)
                .border(1.dp, Color.White.copy(alpha = 0.14f), SyndicShapes.Bubble)
                .padding(horizontal = 12.dp, vertical = 7.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "$name sedang mengetik",
                    color = Color(0xFFE5EDF7),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
                Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    Box(modifier = Modifier.size(5.dp).background(Color.White.copy(alpha = dot1Alpha), CircleShape))
                    Box(modifier = Modifier.size(5.dp).background(Color.White.copy(alpha = dot2Alpha), CircleShape))
                    Box(modifier = Modifier.size(5.dp).background(Color.White.copy(alpha = dot3Alpha), CircleShape))
                }
            }
        }
    }
}
