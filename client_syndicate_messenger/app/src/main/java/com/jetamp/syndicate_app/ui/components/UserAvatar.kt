package com.jetamp.syndicate_app.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jetamp.syndicate_app.data.MessageItem
import com.jetamp.syndicate_app.data.SyndicApiClient
import com.jetamp.syndicate_app.data.SyndicCrypt
import com.jetamp.syndicate_app.data.downloadAvatarToLocal
import com.jetamp.syndicate_app.ui.theme.SyndicColors
import com.jetamp.syndicate_app.ui.theme.SyndicShapes
import java.io.File

private val avatarBitmapCache = java.util.concurrent.ConcurrentHashMap<String, ImageBitmap>()

@Composable
fun UserAvatar(
    api: SyndicApiClient,
    name: String,
    avatarUrl: String?,
    presence: String? = null,
    size: Dp = 40.dp
) {
    var bitmap by remember(avatarUrl) {
        mutableStateOf(avatarUrl?.let { avatarBitmapCache[it] })
    }

    LaunchedEffect(avatarUrl) {
        if (!avatarUrl.isNullOrBlank() && bitmap == null) {
            avatarBitmapCache[avatarUrl]?.let {
                bitmap = it
                return@LaunchedEffect
            }

            api.downloadAvatarToLocal(avatarUrl).onSuccess { file ->
                val bmp = SyndicCrypt.decodeBitmapFromEncryptedFile(file)
                if (bmp != null) {
                    val imgBmp = bmp.asImageBitmap()
                    avatarBitmapCache[avatarUrl] = imgBmp
                    bitmap = imgBmp
                }
            }
        }
    }

    val isAvailable = presence.equals("available", ignoreCase = true) || presence.equals("online", ignoreCase = true)

    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(if (isAvailable) SyndicColors.PureBlack else SyndicColors.SurfaceElevated),
        contentAlignment = Alignment.Center
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap!!,
                contentDescription = name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            val initials = name.trim()
                .split(" ")
                .filter { it.isNotEmpty() }
                .take(2)
                .joinToString("") { it.first().uppercaseChar().toString() }
                .ifEmpty { "SY" }
            Text(
                text = initials,
                color = if (isAvailable) SyndicColors.PureWhite else SyndicColors.PureBlack,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 12.sp,
                letterSpacing = 1.sp
            )
        }
    }
}

@Composable
fun ReadStatusIndicator(message: MessageItem, modifier: Modifier = Modifier, onRetry: (() -> Unit)? = null) {
    val isFailed = message.deliveredAt == "failed"
    val isRead = message.readAt != null
    // Local send-in-progress markers are not a delivery receipt. A second
    // check is shown only after the recipient device ACKs the message.
    val isDelivered = message.deliveredAt != null &&
        message.deliveredAt != "pending" && message.deliveredAt != "sent" && !isFailed

    when {
        isFailed -> {
            Icon(
                imageVector = Icons.Default.AccessTime,
                contentDescription = "Gagal terkirim (Ketuk untuk ulang)",
                tint = Color(0xFFEF4444), // Red clock icon for offline / failed send
                modifier = modifier.size(16.dp).clickable { onRetry?.invoke() }
            )
        }
        isRead -> {
            Icon(
                imageVector = Icons.Default.DoneAll,
                contentDescription = "Read",
                tint = Color(0xFF32B8FF),
                modifier = modifier.size(15.dp)
            )
        }
        isDelivered -> {
            Icon(
                imageVector = Icons.Default.DoneAll,
                contentDescription = "Delivered",
                tint = Color(0xFF71717A),
                modifier = modifier.size(15.dp)
            )
        }
        else -> {
            Icon(
                imageVector = Icons.Default.Done,
                contentDescription = "Sent",
                tint = Color(0xFFA1A1AA),
                modifier = modifier.size(14.dp)
            )
        }
    }
}

@Composable
fun DateHeaderItem(dateString: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .clip(SyndicShapes.Pill)
                .background(Color(0x24FFFFFF))
                .padding(horizontal = 14.dp, vertical = 5.dp)
        ) {
            Text(
                text = dateString.uppercase(),
                color = Color(0xFFE4E4E7),
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.sp
            )
        }
    }
}
