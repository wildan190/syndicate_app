package com.jetamp.syndicate_app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Photo
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jetamp.syndicate_app.data.MessageItem
import com.jetamp.syndicate_app.data.formatVoiceDuration
import com.jetamp.syndicate_app.ui.theme.SyndicColors
import com.jetamp.syndicate_app.ui.theme.SyndicDivider
import com.jetamp.syndicate_app.ui.theme.SyndicShapes

/**
 * Input bar component for Chat Room following BBM Luxury Monochrome guidelines.
 * Supports text input, attachments (2-column grid), and reply preview (no box borders on attach/send, icon-only send).
 */
@Composable
fun ModernChatInputBar(
    input: String,
    uploading: Boolean,
    replyingTo: MessageItem?,
    recording: Boolean = false,
    recordElapsedMs: Long = 0L,
    recordWaveform: List<Int> = emptyList(),
    onInputChange: (String) -> Unit,
    onSend: (String) -> Unit,
    onCancelReply: () -> Unit,
    onPickPhoto: () -> Unit,
    onPickDocument: () -> Unit,
    onPickAudio: () -> Unit,
    onOpenCamera: () -> Unit,
    onMicClick: () -> Unit = {},
    onCancelRecord: () -> Unit = {},
    onSendRecord: () -> Unit = {},
    focusRequester: FocusRequester? = null
) {
    var textState by remember { mutableStateOf(input) }
    var showAttachmentMenu by remember { mutableStateOf(false) }
    val replyPreview = when (replyingTo?.kind) {
        "media" -> replyingTo.fileName?.takeIf { it.isNotBlank() }
            ?: replyingTo.body.takeIf { it.isNotBlank() }
            ?: "[Foto]"
        "voice" -> "[Pesan Suara]"
        "ping" -> "PING!!!"
        else -> replyingTo?.body
            ?.let { body ->
                if (body.startsWith("[Balas ke:")) body.substringAfter("]\n").ifBlank { body } else body
            }
            ?.ifBlank { "[Pesan]" }
            .orEmpty()
    }

    // Sinkronkan hanya saat induk mengosongkan/mengisi input dari luar
    // (mis. setelah kirim, atau saat draft baru dimuat). Tidak memakai `input`
    // sebagai key agar state tidak ter-reset tiap ketikan.
    LaunchedEffect(input) {
        if (input.isEmpty() && textState.isNotEmpty()) {
            textState = ""
        } else if (input.isNotEmpty() && textState.isEmpty()) {
            textState = input
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(SyndicColors.PureWhite)
    ) {
        SyndicDivider()

        // Bilah rekaman voice note (menggantikan bar input saat merekam)
        if (recording) {
            RecordingBar(
                elapsedMs = recordElapsedMs,
                waveform = recordWaveform,
                onCancel = onCancelRecord,
                onSend = onSendRecord
            )
            return@Column
        }

        // Reply Preview Banner
        if (replyingTo != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(SyndicColors.PureWhite)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .width(3.dp)
                        .height(28.dp)
                        .background(SyndicColors.PureBlack, SyndicShapes.Pill)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "MEMBALAS PESAN",
                        color = SyndicColors.InkMuted,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = replyPreview.take(60),
                        color = SyndicColors.PureBlack,
                        fontSize = 12.sp,
                        maxLines = 1
                    )
                }
                Box(
                    modifier = Modifier
                        .clickable(onClick = onCancelReply)
                        .padding(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Batal Balas",
                        tint = SyndicColors.PureBlack,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }

        // Expandable Attachment Options Menu (2-column grid)
        AnimatedVisibility(
            visible = showAttachmentMenu,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(8.dp)
                    .clip(SyndicShapes.Card)
                    .background(SyndicColors.Surface)
                    .border(1.dp, SyndicColors.Border, SyndicShapes.Card)
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(modifier = Modifier.weight(1f)) {
                        AttachmentOptionButton(
                            icon = Icons.Default.Photo,
                            label = "FOTO",
                            onClick = {
                                showAttachmentMenu = false
                                onPickPhoto()
                            }
                        )
                    }
                    Box(modifier = Modifier.weight(1f)) {
                        AttachmentOptionButton(
                            icon = Icons.Default.PhotoCamera,
                            label = "KAMERA",
                            onClick = {
                                showAttachmentMenu = false
                                onOpenCamera()
                            }
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(modifier = Modifier.weight(1f)) {
                        AttachmentOptionButton(
                            icon = Icons.Default.Description,
                            label = "DOKUMEN",
                            onClick = {
                                showAttachmentMenu = false
                                onPickDocument()
                            }
                        )
                    }
                    Box(modifier = Modifier.weight(1f)) {
                        AttachmentOptionButton(
                            icon = Icons.Default.AudioFile,
                            label = "AUDIO",
                            onClick = {
                                showAttachmentMenu = false
                                onPickAudio()
                            }
                        )
                    }
                }
            }
        }

        // Main Input Bar Row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Attachment Toggle Button (No box border)
            Box(
                modifier = Modifier
                    .clickable { showAttachmentMenu = !showAttachmentMenu }
                    .padding(8.dp),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.AttachFile,
                    contentDescription = "Lampiran",
                    tint = if (showAttachmentMenu) SyndicColors.PureBlack else SyndicColors.InkMuted,
                    modifier = Modifier.size(22.dp)
                )
            }

            Spacer(modifier = Modifier.width(4.dp))

            // Kotak input: sudut lembut (bukan pil) agar tidak membulat saat teks
            // panjang, dengan tinggi minimum tetap agar tidak mengecil saat mulai
            // mengetik. Placeholder dirender via decorationBox supaya metrik
            // (fontSize + lineHeight) identik dengan teks asli.
            val fieldTextStyle = TextStyle(
                color = SyndicColors.PureBlack,
                fontSize = 13.5.sp,
                lineHeight = 19.sp,
                fontFamily = FontFamily.SansSerif
            )
            val textFieldModifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 19.dp)
                .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(SyndicShapes.Field)
                    .background(SyndicColors.SurfaceElevated)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                BasicTextField(
                    value = textState,
                    onValueChange = { newText ->
                        textState = newText
                        onInputChange(newText)
                    },
                    enabled = !uploading,
                    cursorBrush = SolidColor(SyndicColors.PureBlack),
                    textStyle = fieldTextStyle,
                    minLines = 1,
                    maxLines = 6,
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Sentences
                    ),
                    modifier = textFieldModifier,
                    decorationBox = { innerTextField ->
                        if (textState.isEmpty()) {
                            Text(
                                text = if (uploading) "MENGUNGGAH MEDIA..." else "Ketik pesan... (p = PING!!!)",
                                style = fieldTextStyle.copy(color = SyndicColors.InkSubtle)
                            )
                        }
                        innerTextField()
                    }
                )
            }

            Spacer(modifier = Modifier.width(4.dp))

            // Send / Rekam (mic) Button
            val canSend = textState.isNotBlank() && !uploading
            val showMic = textState.isBlank() && !uploading
            Box(
                modifier = Modifier
                    .clickable(enabled = canSend || showMic) {
                        if (canSend) {
                            val toSend = textState
                            textState = ""
                            onSend(toSend)
                        } else if (showMic) {
                            onMicClick()
                        }
                    }
                    .padding(8.dp),
                contentAlignment = Alignment.Center
            ) {
                if (showMic) {
                    Icon(
                        imageVector = Icons.Default.Mic,
                        contentDescription = "Rekam pesan suara",
                        tint = SyndicColors.PureBlack,
                        modifier = Modifier.size(22.dp)
                    )
                } else {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Send,
                        contentDescription = "Kirim",
                        tint = if (canSend) SyndicColors.PureBlack else SyndicColors.InkSubtle,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }
    }
}

/**
 * Bilah rekaman voice note: timer, indikator pulse, waveform live, batal & kirim.
 */
@Composable
private fun RecordingBar(
    elapsedMs: Long,
    waveform: List<Int>,
    onCancel: () -> Unit,
    onSend: () -> Unit
) {
    val infiniteTransition = rememberInfiniteTransition(label = "recording_pulse")
    val dotAlpha by infiniteTransition.animateFloat(
        initialValue = 0.3f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(700, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "recording_dot"
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .clip(CircleShape)
                .clickable(onClick = onCancel)
                .padding(8.dp),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Default.Close,
                contentDescription = "Batal merekam",
                tint = Color(0xFFDC2626),
                modifier = Modifier.size(22.dp)
            )
        }

        Spacer(modifier = Modifier.width(2.dp))

        Box(
            modifier = Modifier
                .size(9.dp)
                .background(Color(0xFFDC2626).copy(alpha = dotAlpha), CircleShape)
        )

        Spacer(modifier = Modifier.width(8.dp))

        Text(
            text = formatVoiceDuration(elapsedMs.toInt()),
            color = SyndicColors.PureBlack,
            fontFamily = FontFamily.Monospace,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold
        )

        Spacer(modifier = Modifier.width(10.dp))

        SyndicVoiceWaveform(
            waveform = waveform,
            progress = 1f,
            playedColor = SyndicColors.PureBlack,
            unplayedColor = SyndicColors.InkSubtle,
            modifier = Modifier
                .weight(1f)
                .height(26.dp)
        )

        Spacer(modifier = Modifier.width(10.dp))

        Box(
            modifier = Modifier
                .clip(CircleShape)
                .clickable(onClick = onSend)
                .padding(8.dp),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.Send,
                contentDescription = "Kirim voice note",
                tint = SyndicColors.PureBlack,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}

@Composable
private fun AttachmentOptionButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(SyndicShapes.Field)
            .background(SyndicColors.SurfaceElevated)
            .clickable(onClick = onClick)
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = SyndicColors.PureBlack,
            modifier = Modifier.size(18.dp)
        )
        Text(
            text = label,
            color = SyndicColors.PureBlack,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}
