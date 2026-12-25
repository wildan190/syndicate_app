package com.jetamp.syndicate_app.ui.components

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.foundation.background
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jetamp.syndicate_app.data.CircleItem
import com.jetamp.syndicate_app.data.ContactUser
import com.jetamp.syndicate_app.data.SyndicApiClient
import com.jetamp.syndicate_app.ui.theme.SyndicColors
import com.jetamp.syndicate_app.ui.theme.SyndicDivider
import com.jetamp.syndicate_app.ui.theme.SyndicShapes

/**
 * Header component for Chat Room following BBM Luxury Monochrome guidelines (Dark Header bar, icon-only PING, no box on back button, no PIN).
 */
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

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(SyndicColors.PureBlack)
            .statusBarsPadding()
            // Tinggi konten disamakan dengan top bar halaman Chats (56.dp) agar
            // ukuran header konsisten secara vertikal di seluruh aplikasi.
            .height(56.dp)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Back Button (ikon bulat lembut, tanpa blok gelap)
        Box(
            modifier = Modifier
                .clip(CircleShape)
                .clickable(onClick = onBack)
                .padding(8.dp),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = "Kembali",
                tint = SyndicColors.PureWhite,
                modifier = Modifier.size(20.dp)
            )
        }

        Spacer(modifier = Modifier.width(4.dp))

        // Avatar
        UserAvatar(
            api = api,
            name = headerTitle,
            avatarUrl = avatarUrl,
            presence = presence,
            size = 36.dp
        )

        Spacer(modifier = Modifier.width(12.dp))

        // Title and Info
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = headerTitle,
                    color = SyndicColors.PureWhite,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.5.sp,
                    maxLines = 1
                )
                if (!isDirect) {
                    Spacer(modifier = Modifier.width(6.dp))
                    Box(
                        modifier = Modifier
                            .background(Color(0x1FFFFFFF), SyndicShapes.Pill)
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = "${circle.memberCount} MBR",
                            color = Color(0xFFE4E4E7),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 8.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(1.dp))

            if (isPeerTyping) {
                Text(
                    text = "sedang mengetik...",
                    color = Color(0xFF22C55E),
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.Medium
                )
            } else if (!isDirect) {
                Text(
                    text = "Circle • maks 30 anggota",
                    color = Color(0xFF9CA3AF),
                    fontSize = 9.5.sp
                )
            } else {
                val lastSeenText = if (presence.equals("online", ignoreCase = true) || presence.equals("available", ignoreCase = true)) {
                    "Online"
                } else {
                    com.jetamp.syndicate_app.data.SyndicCrypt.formatLastSeen(peerUser?.lastSeenAt)
                }
                Text(
                    text = lastSeenText,
                    color = Color(0xFF9CA3AF),
                    fontSize = 9.5.sp
                )
            }
        }

        Spacer(modifier = Modifier.width(8.dp))

        // PING Button (ikon bulat lembut)
        Box(
            modifier = Modifier
                .clip(CircleShape)
                .clickable(onClick = onSendPing)
                .padding(8.dp),
            contentAlignment = Alignment.Center
        ) {
            SyndicConciergeBellIcon(
                color = SyndicColors.PureWhite,
                modifier = Modifier.size(20.dp)
            )
        }
    }
    SyndicDivider(color = Color(0xFF27272A))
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
                .background(SyndicColors.SurfaceElevated, SyndicShapes.Bubble)
                .padding(horizontal = 12.dp, vertical = 7.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "$name sedang mengetik",
                    color = SyndicColors.InkMuted,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
                Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    Box(modifier = Modifier.size(5.dp).background(SyndicColors.PureBlack.copy(alpha = dot1Alpha), CircleShape))
                    Box(modifier = Modifier.size(5.dp).background(SyndicColors.PureBlack.copy(alpha = dot2Alpha), CircleShape))
                    Box(modifier = Modifier.size(5.dp).background(SyndicColors.PureBlack.copy(alpha = dot3Alpha), CircleShape))
                }
            }
        }
    }
}
