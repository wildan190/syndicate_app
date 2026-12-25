package com.jetamp.syndicate_app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.util.lerp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jetamp.syndicate_app.data.CircleItem
import com.jetamp.syndicate_app.data.ContactUser
import com.jetamp.syndicate_app.data.MessageItem
import com.jetamp.syndicate_app.data.SyndicApiClient
import com.jetamp.syndicate_app.data.SyndicCrypt
import com.jetamp.syndicate_app.data.formatVoiceDuration
import com.jetamp.syndicate_app.ui.theme.SyndicColors
import com.jetamp.syndicate_app.ui.theme.SyndicDivider
import com.jetamp.syndicate_app.ui.theme.SyndicShapes
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Lapisan gelombang gelap hardcoded untuk latar ruang chat.
 * Koordinat mengikuti viewBox 400x800 (preserveAspectRatio="none") dari SVG referensi:
 * 4 path beranimasi (durasi 12s/15s/18s/21s) yang mengalir bolak-balik (A -> B -> A).
 */
private data class WavyLayer(
    val baseY: Float,
    val c1: List<Float>,
    val c1Alt: List<Float>,
    val c2: List<Float>,
    val c2Alt: List<Float>,
    val fill: Color,
    val durationMs: Int
)

private val syndicWavyLayers = listOf(
    WavyLayer(140f, listOf(100f, 60f), listOf(130f, 240f), listOf(220f, 260f), listOf(260f, 40f), Color(0xFF1C202A), 12000),
    WavyLayer(320f, listOf(130f, 440f), listOf(100f, 210f), listOf(250f, 200f), listOf(280f, 430f), Color(0xFF151821), 15000),
    WavyLayer(500f, listOf(90f, 400f), listOf(160f, 600f), listOf(240f, 610f), listOf(270f, 390f), Color(0xFF101219), 18000),
    WavyLayer(660f, listOf(140f, 750f), listOf(110f, 560f), listOf(270f, 560f), listOf(250f, 760f), Color(0xFF0B0D12), 21000)
)

/**
 * Latar ruang chat: animasi dark bergelombang (hardcoded), menggantikan guilloche light sebelumnya.
 */
@Composable
fun SyndicLuxuryChatBackground(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val infiniteTransition = rememberInfiniteTransition(label = "wavy_bg_anim")
    // Satu progres per lapisan; durasi tiap lapisan berbeda lalu di-REVERSE
    // (A -> B -> A) agar gelombang mengalir bolak-balik seperti animasi SVG aslinya.
    val progresses = syndicWavyLayers.mapIndexed { index, layer ->
        infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = layer.durationMs, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "wavy_layer_$index"
        )
    }

    Box(modifier = modifier.fillMaxSize()) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val sx = w / 400f
            val sy = h / 800f
            val strokeColor = Color(0xFFAAB4C8).copy(alpha = 0.16f)
            val strokeWidth = 1.dp.toPx()

            drawRect(color = Color(0xFF07080B))

            syndicWavyLayers.forEachIndexed { index, layer ->
                val p = progresses[index].value
                val c1x = lerp(layer.c1[0], layer.c1Alt[0], p) * sx
                val c1y = lerp(layer.c1[1], layer.c1Alt[1], p) * sy
                val c2x = lerp(layer.c2[0], layer.c2Alt[0], p) * sx
                val c2y = lerp(layer.c2[1], layer.c2Alt[1], p) * sy
                val baseY = layer.baseY * sy

                val path = Path().apply {
                    moveTo(0f, baseY)
                    cubicTo(c1x, c1y, c2x, c2y, w, baseY)
                    lineTo(w, h)
                    lineTo(0f, h)
                    close()
                }
                drawPath(path, layer.fill)
                drawPath(path, strokeColor, style = Stroke(width = strokeWidth))
            }
        }

        content()
    }
}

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

            Spacer(modifier = Modifier.height(3.dp))

            if (isPeerTyping) {
                Text(
                    text = "sedang mengetik...",
                    color = Color(0xFF22C55E),
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Medium
                )
            } else if (!isDirect) {
                Text(
                    text = "Circle • maks 30 anggota",
                    color = Color(0xFF9CA3AF),
                    fontSize = 10.5.sp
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
                    fontSize = 10.5.sp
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
    onSendRecord: () -> Unit = {}
) {
    var textState by remember { mutableStateOf(input) }
    var showAttachmentMenu by remember { mutableStateOf(false) }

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
                        text = replyingTo.body.take(60),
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
                    modifier = Modifier.fillMaxWidth(),
                    decorationBox = { innerTextField ->
                        if (textState.isEmpty()) {
                            Text(
                                text = if (uploading) "MENGUNGGAH MEDIA..." else "Ketik pesan...",
                                color = SyndicColors.InkSubtle,
                                fontSize = 13.5.sp,
                                lineHeight = 19.sp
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

/**
 * Grafik gelombang suara (waveform) dari array amplitudo 0..100.
 * Bar sebelum [progress] memakai [playedColor], sisanya [unplayedColor].
 * Bila [playhead] aktif, digambar garis vertikal tipis pada posisi [progress]
 * sebagai penanda posisi putar (playhead) yang jelas.
 *
 * Bila [onSeek] diberikan, waveform dapat digeser (scrub) dengan tap atau
 * drag horizontal; callback menerima posisi sebagai fraksi 0f..1f.
 */
@Composable
fun SyndicVoiceWaveform(
    waveform: List<Int>,
    progress: Float,
    playedColor: Color,
    unplayedColor: Color,
    modifier: Modifier = Modifier,
    playhead: Boolean = false,
    onSeek: ((Float) -> Unit)? = null
) {
    // onSeek dibaca lewat rememberUpdatedState + pointerInput(Unit) agar handler gesture
    // tidak di-restart saat recomposisi progres (yang terjadi tiap tick) — restart itu
    // akan membatalkan drag yang sedang berjalan.
    val currentOnSeek by rememberUpdatedState(onSeek)
    val seekModifier = if (onSeek != null) {
        Modifier
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        currentOnSeek?.invoke((offset.x / size.width.toFloat()).coerceIn(0f, 1f))
                    }
                ) { change, _ ->
                    currentOnSeek?.invoke((change.position.x / size.width.toFloat()).coerceIn(0f, 1f))
                }
            }
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    currentOnSeek?.invoke((offset.x / size.width.toFloat()).coerceIn(0f, 1f))
                }
            }
    } else {
        Modifier
    }

    Canvas(modifier = modifier.then(seekModifier)) {
        val count = waveform.size
        if (count == 0) return@Canvas
        val gap = 2.dp.toPx()
        val barWidth = ((size.width - gap * (count - 1)) / count).coerceAtLeast(1f)
        val clamped = progress.coerceIn(0f, 1f)
        val playedCount = (clamped * count).toInt()

        var x = 0f
        waveform.forEachIndexed { index, value ->
            val fraction = (value / 100f).coerceIn(0f, 1f).coerceAtLeast(0.12f)
            val barHeight = size.height * fraction
            val top = (size.height - barHeight) / 2f
            drawRoundRect(
                color = if (index < playedCount) playedColor else unplayedColor,
                topLeft = Offset(x, top),
                size = Size(barWidth, barHeight),
                cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f)
            )
            x += barWidth + gap
        }

        // Penanda posisi putar: garis vertikal di ujung bagian yang sudah diputar.
        if (playhead && clamped > 0f && clamped < 1f) {
            val lineX = size.width * clamped
            drawLine(
                color = playedColor,
                start = Offset(lineX, 0f),
                end = Offset(lineX, size.height),
                strokeWidth = 2.dp.toPx(),
                cap = StrokeCap.Round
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

/**
 * Utility functions for date formatting in chat components.
 */
fun formatTimestamp(timestampStr: String): String {
    if (timestampStr.isBlank()) return ""
    return runCatching {
        val parser = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val date = parser.parse(timestampStr) ?: Date()
        val formatter = SimpleDateFormat("HH:mm", Locale.getDefault())
        formatter.format(date)
    }.getOrElse {
        if (timestampStr.length >= 16 && timestampStr.contains("T")) {
            timestampStr.substringAfter("T").take(5)
        } else if (timestampStr.length >= 5) {
            timestampStr.takeLast(5)
        } else {
            timestampStr
        }
    }
}

fun getFormattedDateHeader(timestampStr: String): String {
    if (timestampStr.isBlank()) return "HARI INI"
    return runCatching {
        val datePart = timestampStr.take(10)
        val todayPart = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        val yesterdayPart = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(System.currentTimeMillis() - 86400000L))

        when (datePart) {
            todayPart -> "HARI INI"
            yesterdayPart -> "KEMARIN"
            else -> {
                val d = SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(datePart) ?: Date()
                SimpleDateFormat("d MMMM yyyy", Locale.forLanguageTag("id-ID")).format(d)
            }
        }
    }.getOrDefault("HARI INI")
}
