package com.jetamp.syndicate_app.ui.components.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.outlined.EmojiEmotions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.jetamp.syndicate_app.ui.components.SyndicEmojiPicker
import com.jetamp.syndicate_app.ui.theme.SyndicColors
import com.jetamp.syndicate_app.ui.theme.SyndicShapes

@Composable
fun MessageActionBar(
    isMine: Boolean,
    onReact: (String) -> Unit,
    onReply: () -> Unit,
    onCopy: () -> Unit,
    onDeleteForMe: () -> Unit,
    onDeleteForEveryone: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showEmojiPicker by remember { mutableStateOf(false) }
    if (showEmojiPicker) {
        Dialog(onDismissRequest = { showEmojiPicker = false }) {
            Column(
                modifier = Modifier.fillMaxWidth().clip(SyndicShapes.Sheet)
                    .background(SyndicColors.GlassStrong).padding(14.dp)
            ) {
                Text("Pilih reaksi", color = SyndicColors.Ice, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(10.dp))
                SyndicEmojiPicker(
                    modifier = Modifier.fillMaxWidth().height(340.dp).clip(SyndicShapes.Field),
                    onEmojiPicked = { emoji -> showEmojiPicker = false; onReact(emoji) }
                )
                TextButton(onClick = { showEmojiPicker = false }, modifier = Modifier.align(Alignment.End)) {
                    Text("Tutup", color = SyndicColors.Ice)
                }
            }
        }
    }
    val actions = buildList {
        add(Triple(Icons.AutoMirrored.Filled.Reply, "Balas", onReply))
        add(Triple(Icons.Default.ContentCopy, "Salin", onCopy))
        add(Triple(Icons.Default.Delete, "Hapus untuk saya", onDeleteForMe))
        if (isMine) {
            add(Triple(Icons.Default.DeleteForever, "Hapus untuk semua", onDeleteForEveryone))
        }
    }

    Column(
        modifier = modifier
            .width(220.dp)
            .padding(4.dp),
        horizontalAlignment = if (isMine) Alignment.End else Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        actions.forEach { (icon, label, action) ->
            key("action_$label") {
                MessageActionButton(
                    icon = icon,
                    label = label,
                    onClick = action,
                    danger = label.startsWith("Hapus"),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier.clip(SyndicShapes.Pill).background(Color(0xFF1A2B42))
                    .clickable { showEmojiPicker = true }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Outlined.EmojiEmotions, null, tint = SyndicColors.Ice, modifier = Modifier.size(17.dp))
                    Text("Emoji", color = SyndicColors.Ice, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun MessageActionButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    danger: Boolean = false
) {
    val contentColor = if (danger) Color(0xFFFF8290) else SyndicColors.Ice

    Row(
        modifier = modifier
            .shadow(10.dp, SyndicShapes.Field)
            .clip(SyndicShapes.Field)
            .background(SyndicColors.GlassStrong)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = contentColor,
            modifier = Modifier.size(16.dp)
        )
        Spacer(modifier = Modifier.width(10.dp))
        Text(
            text = label,
            color = contentColor,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
fun MessageDeleteConfirmationDialog(
    forEveryone: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    val title = if (forEveryone) "Hapus untuk semua?" else "Hapus untuk saya?"
    val description = if (forEveryone) {
        "Pesan ini akan dihapus dari percakapan untuk semua orang."
    } else {
        "Pesan ini akan hilang dari percakapan di perangkat Anda."
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 360.dp)
                .padding(horizontal = 24.dp)
                .shadow(24.dp, SyndicShapes.Sheet)
                .clip(SyndicShapes.Sheet)
                .background(SyndicColors.GlassStrong)
                .padding(start = 22.dp, top = 22.dp, end = 22.dp, bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(13.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .clip(CircleShape)
                        .background(Color(0x24FF6577)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (forEveryone) Icons.Default.DeleteForever else Icons.Default.DeleteOutline,
                        contentDescription = null,
                        tint = Color(0xFFFF8290),
                        modifier = Modifier.size(22.dp)
                    )
                }
                Text(
                    text = title,
                    color = SyndicColors.Ice,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            Text(
                text = description,
                color = SyndicColors.MutedIce,
                fontSize = 14.sp,
                lineHeight = 20.sp
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .clip(SyndicShapes.Pill)
                        .clickable(onClick = onDismiss)
                        .padding(horizontal = 16.dp, vertical = 11.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("Batal", color = SyndicColors.MutedIce, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
                Box(
                    modifier = Modifier
                        .clip(SyndicShapes.Pill)
                        .background(Color(0xFFE45666))
                        .clickable(onClick = onConfirm)
                        .padding(horizontal = 18.dp, vertical = 11.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("Hapus", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
