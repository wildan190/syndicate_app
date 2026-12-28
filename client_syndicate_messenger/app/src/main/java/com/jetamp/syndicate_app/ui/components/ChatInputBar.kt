package com.jetamp.syndicate_app.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.jetamp.syndicate_app.data.MessageItem
import com.jetamp.syndicate_app.data.formatVoiceDuration

import com.jetamp.syndicate_app.ui.theme.SyndicColors
import com.jetamp.syndicate_app.ui.theme.SyndicShapes
import kotlinx.coroutines.launch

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
    focusRequester: androidx.compose.ui.focus.FocusRequester? = null,
    keyboardVisible: Boolean = false,
    onFocus: suspend () -> Unit = {}
) {
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val focusScope = rememberCoroutineScope()
    var textFieldCanFocus by remember { mutableStateOf(false) }
    var hadVisibleKeyboard by remember { mutableStateOf(false) }

    fun focusAfterPreparingRoom() {
        focusScope.launch {
            onFocus()
            textFieldCanFocus = true
            androidx.compose.runtime.withFrameNanos { }
            focusRequester?.requestFocus()
            keyboardController?.show()
        }
    }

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
                if (body.startsWith("[Balas ke:"))
                    body.substringAfter("]\n").ifBlank { body }
                else body
            }
            ?.ifBlank { "[Pesan]" }
            .orEmpty()
    }

    LaunchedEffect(input) {
        if (input != textState) {
            textState = input
        }
    }
    LaunchedEffect(replyingTo?.id) {
        if (replyingTo != null) textFieldCanFocus = true
    }
    LaunchedEffect(keyboardVisible) {
        if (keyboardVisible) {
            hadVisibleKeyboard = true
        } else if (hadVisibleKeyboard) {
            // A closed IME must return the field to the guarded first-tap path.
            // Otherwise the still-focused BasicTextField reopens the keyboard
            // directly and bypasses the room's pre-scroll step.
            hadVisibleKeyboard = false
            textFieldCanFocus = false
            focusManager.clearFocus(force = true)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color.Transparent)
            .clickable(
                indication = null,
                interactionSource = remember { MutableInteractionSource() }
            ) { focusAfterPreparingRoom() }
    ) {

        // Voice recording replaces the normal input.
        if (recording) {
            RecordingBar(
                elapsedMs = recordElapsedMs,
                waveform = recordWaveform,
                onCancel = onCancelRecord,
                onSend = onSendRecord
            )
            return@Column
        }

        // Reply preview.
        if (replyingTo != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    // Match the reply card's right and left edges to the text
                    // field above the send button, instead of spanning the full
                    // composer including the send control.
                    .padding(start = 12.dp, end = 68.dp, bottom = 4.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0xFF122B48))
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .width(3.dp)
                        .height(32.dp)
                        .background(
                            Color(0xFF62B5FF),
                            CircleShape
                        )
                )

                Spacer(Modifier.width(9.dp))

                Column(Modifier.weight(1f)) {
                    Text(
                        "MEMBALAS PESAN",
                        color = Color(0xFF9BCBFF),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold
                    )

                    Text(
                        replyPreview.take(60),
                        color = Color.White,
                        fontSize = 12.sp,
                        maxLines = 1
                    )
                }

                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "Batal balas",
                    tint = SyndicColors.InkMuted,
                    modifier = Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onCancelReply)
                        .padding(7.dp)
                )
            }
        }

        if (showAttachmentMenu) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp)
                    .shadow(16.dp, RoundedCornerShape(22.dp))
                    .clip(RoundedCornerShape(22.dp))
                    .background(Color(0xFF101D30))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Lampiran & Emoji", color = SyndicColors.Ice, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    AttachmentGridOption(Icons.Default.Photo, "Foto", Color(0xFF456A93)) {
                        showAttachmentMenu = false
                        onPickPhoto()
                    }
                    AttachmentGridOption(Icons.Default.PhotoCamera, "Kamera", Color(0xFF497B83)) {
                        showAttachmentMenu = false
                        onOpenCamera()
                    }
                    AttachmentGridOption(Icons.Default.Description, "Dokumen", Color(0xFF3B6994)) {
                        showAttachmentMenu = false
                        onPickDocument()
                    }
                    AttachmentGridOption(Icons.Default.AudioFile, "Audio", Color(0xFF6D5D86)) {
                        showAttachmentMenu = false
                        onPickAudio()
                    }
                }
                SyndicEmojiPicker(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(270.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color(0xFF081321)),
                    onEmojiPicked = { emoji ->
                        textState += emoji
                        onInputChange(textState)
                        showAttachmentMenu = false
                        focusAfterPreparingRoom()
                    }
                )
            }
        }

        // Composer stays at the bottom while its attachment panel expands above it.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    horizontal = 12.dp,
                    vertical = 8.dp
                ),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {

            // Input field floats over the chat background as a glass capsule.
            Row(
                modifier = Modifier
                    .weight(1f)
                    .shadow(14.dp, RoundedCornerShape(26.dp))
                    .clip(RoundedCornerShape(26.dp))
                    .background(Color(0xF51B2D49))
                    .padding(
                        horizontal = 13.dp,
                        vertical = 10.dp
                    ),
                verticalAlignment = Alignment.CenterVertically
            ) {

                // Attachment button INSIDE input.
                Icon(
                    imageVector = Icons.Default.AttachFile,
                    contentDescription = "Lampiran",
                    tint = if (showAttachmentMenu) Color(0xFF78BFFF) else Color.White,
                    modifier = Modifier
                        .size(25.dp)
                        .clip(CircleShape)
                        .clickable {
                            val opening = !showAttachmentMenu
                            showAttachmentMenu = opening
                            if (opening) keyboardController?.hide()
                            else {
                                focusAfterPreparingRoom()
                            }
                        }
                )

                Spacer(Modifier.width(10.dp))

                val fieldStyle = TextStyle(
                    color = Color.White,
                    fontSize = 15.sp,
                    lineHeight = 19.sp,
                    fontFamily = FontFamily.SansSerif
                )

                Box(modifier = Modifier.weight(1f)) {
                BasicTextField(
                    value = textState,
                    onValueChange = {
                        textState = it
                        onInputChange(it)
                    },
                    enabled = !uploading,
                    cursorBrush = SolidColor(Color.White),
                    textStyle = fieldStyle,
                    minLines = 1,
                    maxLines = 6,
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Sentences
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 20.dp)
                        .focusProperties { canFocus = textFieldCanFocus }
                        .onFocusChanged { state ->
                            if (state.isFocused) {
                                showAttachmentMenu = false
                            }
                        }
                        .then(
                            if (focusRequester != null)
                                Modifier.focusRequester(focusRequester)
                            else Modifier
                        ),
                    decorationBox = { innerTextField ->
                        Box {
                            if (textState.isEmpty()) {
                                Text(
                                    text = if (uploading)
                                        "MENGUNGGAH MEDIA..."
                                    else
                                        "Ketik pesan...",
                                    style = fieldStyle.copy(
                                        color = Color(0xFFB5C9DF)
                                    )
                                )
                            }
                            innerTextField()
                        }
                    }
                )
                    if (!textFieldCanFocus) {
                        Box(
                            modifier = Modifier
                                .matchParentSize()
                                .clickable(
                                    indication = null,
                                    interactionSource = remember { MutableInteractionSource() }
                                ) { focusAfterPreparingRoom() }
                        )
                    }
                }

                Spacer(Modifier.width(6.dp))

                Icon(
                    imageVector = Icons.Default.PhotoCamera,
                    contentDescription = "Buka kamera",
                    tint = Color.White,
                    modifier = Modifier
                        .size(23.dp)
                        .clickable {
                            onOpenCamera()
                        }
                )
            }

            // Second part: separate floating send/microphone button.
            val canSend = textState.isNotBlank() && !uploading
            val showMic = textState.isBlank() && !uploading

            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(
                        if (canSend || uploading)
                            Color(0xFF0678E8)
                        else
                            Color(0x75425289)
                    )
                    .clickable(
                        enabled = canSend || showMic
                    ) {
                        if (canSend) {
                            val message = textState
                            textState = ""
                            onSend(message)
                        } else if (showMic) {
                            onMicClick()
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                if (uploading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(21.dp),
                        color = Color.White,
                        strokeWidth = 2.dp
                    )
                } else {
                    Icon(
                        imageVector = if (showMic)
                            Icons.Default.Mic
                        else
                            Icons.AutoMirrored.Filled.Send,
                        contentDescription = if (showMic)
                            "Rekam pesan suara"
                        else
                            "Kirim pesan",
                        tint = Color.White,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }
    }


}

/**
 * Attachment menu option.
 */
@Composable
private fun AttachmentGridOption(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    color: Color,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(7.dp),
        modifier = Modifier
            .width(70.dp)
            .clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .size(52.dp)
                .clip(RoundedCornerShape(17.dp))
                .background(color),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = Color.White,
                modifier = Modifier.size(25.dp)
            )
        }

        Text(
            text = label,
            color = SyndicColors.Ice,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

/**
 * Voice recording bar.
 */
@Composable
private fun RecordingBar(
    elapsedMs: Long,
    waveform: List<Int>,
    onCancel: () -> Unit,
    onSend: () -> Unit
) {
    val infiniteTransition = rememberInfiniteTransition(
        label = "recording_pulse"
    )

    val dotAlpha by infiniteTransition.animateFloat(
        initialValue = 0.3f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                700,
                easing = LinearEasing
            ),
            repeatMode = RepeatMode.Reverse
        ),
        label = "recording_dot"
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Default.Close,
            contentDescription = "Batal merekam",
            tint = Color(0xFFDC2626),
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .clickable(onClick = onCancel)
                .padding(9.dp)
        )

        Spacer(Modifier.width(4.dp))

        Box(
            modifier = Modifier
                .size(9.dp)
                .background(
                    Color(0xFFDC2626).copy(alpha = dotAlpha),
                    CircleShape
                )
        )

        Spacer(Modifier.width(9.dp))

        Text(
            text = formatVoiceDuration(elapsedMs.toInt()),
            color = SyndicColors.PureBlack,
            fontFamily = FontFamily.Monospace,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold
        )

        Spacer(Modifier.width(12.dp))

        SyndicVoiceWaveform(
            waveform = waveform,
            progress = 1f,
            playedColor = SyndicColors.PureBlack,
            unplayedColor = SyndicColors.InkSubtle,
            modifier = Modifier
                .weight(1f)
                .height(26.dp)
        )

        Spacer(Modifier.width(12.dp))

        Box(
            modifier = Modifier
                .size(42.dp)
                .clip(CircleShape)
                .background(SyndicColors.PureBlack)
                .clickable(onClick = onSend),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.Send,
                contentDescription = "Kirim voice note",
                tint = SyndicColors.PureWhite,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}
