package com.jetamp.syndicate_app.ui.components.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jetamp.syndicate_app.data.CircleItem
import com.jetamp.syndicate_app.data.ContactUser
import com.jetamp.syndicate_app.data.SyndicApiClient
import com.jetamp.syndicate_app.ui.components.UserAvatar
import com.jetamp.syndicate_app.ui.theme.SyndicColors

@Composable
fun SyndicChatHeader(
    api: SyndicApiClient,
    circle: CircleItem,
    peerUser: ContactUser?,
    isPeerTyping: Boolean,
    onBack: () -> Unit,
    onSendPing: () -> Unit,
    modifier: Modifier = Modifier
) {
    val title = peerUser?.displayName ?: circle.name

    BoxWithConstraints(
        modifier = modifier.fillMaxWidth().height(104.dp).padding(horizontal = 16.dp)
    ) {
        val sideSlot = if (maxWidth < 360.dp) 72.dp else 88.dp
        val titleMaxWidth = maxWidth - 132.dp
        Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
        // Kiri: Tombol Kembali (Arrow Back) - Floating
        Box(Modifier.width(sideSlot), contentAlignment = Alignment.CenterStart) {
            Box(
                modifier = Modifier.size(40.dp).clip(CircleShape)
                    .background(Color(0xFF1B2B40))
                    .clickable(onClick = onBack),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "Kembali", tint = Color.White, modifier = Modifier.size(19.dp))
            }
        }

        Spacer(modifier = Modifier.weight(1f))

        // Kanan: Bungkus 1 kapsul untuk Voice Call & Video Call
        Row(
            modifier = Modifier
                .width(sideSlot)
                .wrapContentWidth(Alignment.End)
                .clip(RoundedCornerShape(20.dp))
                .background(Color(0xFF1B2B40))
                .padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .clickable(onClick = { /* Voice call */ }),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Outlined.Call,
                    contentDescription = "Voice Call",
                    tint = Color.White,
                    modifier = Modifier.size(16.dp)
                )
            }
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .clickable(onClick = { /* Video call */ }),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Outlined.Videocam,
                    contentDescription = "Video Call",
                    tint = Color.White,
                    modifier = Modifier.size(17.dp)
                )
            }
        }
        }

        // Anchor the identity to the actual center of the available width, independent
        // of the different visual widths of the back and call controls.
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.align(Alignment.Center).clickable(onClick = onSendPing)
        ) {
            Box(modifier = Modifier.size(46.dp).clip(CircleShape)) {
                UserAvatar(
                    api = api,
                    name = title,
                    avatarUrl = peerUser?.avatarUrl,
                    presence = peerUser?.presence ?: "offline",
                    size = 46.dp
                )
            }
            Spacer(modifier = Modifier.height(9.dp))
            Row(
                modifier = Modifier
                    .widthIn(max = titleMaxWidth)
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color(0xFF24466A))
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Text(
                    text = if (isPeerTyping) "sedang mengetik..." else title,
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    textAlign = TextAlign.Center
                )
                if (!isPeerTyping) Text(" ›", color = Color(0xFF9BCBFF), fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}
