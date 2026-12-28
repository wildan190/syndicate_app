package com.jetamp.syndicate_app.ui.components

import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.util.LruCache
import android.graphics.drawable.AnimatedImageDrawable
import android.widget.ImageView
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.text.ClickableText
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PriorityHigh
import androidx.compose.material.icons.filled.Reply
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.outlined.EmojiEmotions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush as GradientBrush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import com.jetamp.syndicate_app.data.MessageItem
import com.jetamp.syndicate_app.data.AttachmentPolicy
import com.jetamp.syndicate_app.data.SyndicApiClient
import com.jetamp.syndicate_app.data.SyndicCrypt
import com.jetamp.syndicate_app.data.SyndicVoicePlayer
import com.jetamp.syndicate_app.data.downloadMediaToLocal
import com.jetamp.syndicate_app.data.downloadVoiceToLocal
import com.jetamp.syndicate_app.data.formatVoiceDuration
import com.jetamp.syndicate_app.ui.theme.SyndicColors
import com.jetamp.syndicate_app.ui.theme.SyndicDivider
import com.jetamp.syndicate_app.ui.theme.SyndicOutlinedButton
import com.jetamp.syndicate_app.ui.theme.SyndicShapes
import com.jetamp.syndicate_app.ui.components.PdfAttachmentPreviewDialog
import com.jetamp.syndicate_app.ui.components.SandboxedWebPreviewDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.min
import kotlin.math.roundToInt

private val thumbnailBitmapCache = object : LruCache<String, androidx.compose.ui.graphics.ImageBitmap>(16 * 1024) {
    override fun sizeOf(key: String, value: androidx.compose.ui.graphics.ImageBitmap): Int =
        (value.asAndroidBitmap().allocationByteCount / 1024).coerceAtLeast(1)
}

private fun decodeThumbnail(path: String, targetDimension: Int): androidx.compose.ui.graphics.ImageBitmap? {
    val fileBytes = runCatching { File(path).readBytes() }.getOrNull() ?: return null
    // Downloaded media is stored encrypted in the local cache. Decode the raw
    // bytes first for legacy/plain local files, then try the local media key.
    val candidates = listOf(fileBytes, runCatching { SyndicCrypt.decryptBytes(fileBytes) }.getOrNull())
        .filterNotNull()
    val decoded = candidates.firstNotNullOfOrNull { bytes ->
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth > 0 && bounds.outHeight > 0) bytes to bounds else null
    } ?: return null
    val (bytes, bounds) = decoded
    val maxDimension = maxOf(bounds.outWidth, bounds.outHeight)

    var sampleSize = 1
    while (maxDimension / (sampleSize * 2) >= targetDimension) {
        sampleSize *= 2
    }

    return BitmapFactory.decodeByteArray(
        bytes,
        0,
        bytes.size,
        BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = android.graphics.Bitmap.Config.RGB_565
        }
    )?.asImageBitmap()
}

private class MessageBubbleTailShape(private val isMine: Boolean) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val radius = with(density) { 20.dp.toPx() }.coerceAtMost(size.width / 4f)
        val tailHeight = with(density) { 9.dp.toPx() }.coerceAtMost(size.height / 4f)
        val tailWidth = with(density) { 14.dp.toPx() }.coerceAtMost(size.width / 5f)
        val bodyBottom = size.height - tailHeight
        val path = Path().apply {
            moveTo(radius, 0f)
            lineTo(size.width - radius, 0f)
            quadraticTo(size.width, 0f, size.width, radius)
            lineTo(size.width, bodyBottom - radius)
            quadraticTo(size.width, bodyBottom, size.width - radius, bodyBottom)
            if (isMine) {
                lineTo(size.width - tailWidth, bodyBottom)
                quadraticTo(size.width - tailWidth * 0.35f, bodyBottom + tailHeight * 0.25f, size.width - tailWidth * 0.28f, size.height)
                quadraticTo(size.width - tailWidth * 0.1f, size.height - tailHeight * 0.1f, size.width - tailWidth * 0.9f, bodyBottom - 1f)
            } else {
                lineTo(tailWidth, bodyBottom)
                quadraticTo(tailWidth * 0.35f, bodyBottom + tailHeight * 0.25f, tailWidth * 0.28f, size.height)
                quadraticTo(tailWidth * 0.1f, size.height - tailHeight * 0.1f, tailWidth * 0.9f, bodyBottom - 1f)
            }
            lineTo(radius, bodyBottom)
            quadraticTo(0f, bodyBottom, 0f, bodyBottom - radius)
            lineTo(0f, radius)
            quadraticTo(0f, 0f, radius, 0f)
            close()
        }
        return Outline.Generic(path)
    }
}

/** Data kutipan balasan yang diparse dari header "[Balas ke: ...]". */
private data class QuotedRef(
    val messageId: String,
    val senderId: String,
    val kind: String,
    val mediaUrl: String?,
    val mediaKey: String?,
    val preview: String
)

/**
 * Parse header kutipan. Mendukung format baru
 * `[Balas ke: senderId|kind|mediaUrl|mediaKey|preview]` dan format lama `[Balas ke: "teks"]`.
 */
private fun parseQuotedRef(body: String): QuotedRef? {
    if (!body.startsWith("[Balas ke:")) return null
    // A reply preview may itself have contained an older reply header. The
    // outer header is the final `]\n` before the actual message body.
    val headerEnd = body.lastIndexOf("]\n")
    if (headerEnd < 0) return null
    val header = body.substring("[Balas ke:".length, headerEnd)
    val parts = header.split("|", limit = 6)
    return if (parts.size >= 6) {
        QuotedRef(
            messageId = parts[0].trim(),
            senderId = parts[1].trim(),
            kind = parts[2].trim().ifEmpty { "text" },
            mediaUrl = parts[3].trim().takeIf { it.isNotEmpty() },
            mediaKey = parts[4].trim().takeIf { it.isNotEmpty() },
            preview = parts[5].trim()
        )
    } else if (parts.size >= 5) {
        QuotedRef(
            messageId = "",
            senderId = parts[0].trim(),
            kind = parts[1].trim().ifEmpty { "text" },
            mediaUrl = parts[2].trim().takeIf { it.isNotEmpty() },
            mediaKey = parts[3].trim().takeIf { it.isNotEmpty() },
            preview = parts[4].trim()
        )
    } else {
        QuotedRef(messageId = "", senderId = "", kind = "text", mediaUrl = null, mediaKey = null, preview = header.trim().trim('"'))
    }
}

@Composable
fun FullScreenImageViewer(
    file: File,
    onDismiss: () -> Unit,
    onResend: ((File) -> Unit)? = null
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    var savedMsg by remember { mutableStateOf<String?>(null) }
    val bitmap = remember(file.absolutePath) {
        runCatching {
            val bytes = file.readBytes()
            val raw = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                ?: runCatching {
                    val clear = SyndicCrypt.decryptBytes(bytes)
                    BitmapFactory.decodeByteArray(clear, 0, clear.size)
                }.getOrNull()
            raw?.asImageBitmap()
        }.getOrNull()
    }
    val androidBitmap = remember(bitmap) { bitmap?.asAndroidBitmap() }

    // Zoom & pan
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }

    // Corat-coret (doodle)
    var drawMode by remember { mutableStateOf(false) }
    val strokes = remember { mutableStateListOf<List<Offset>>() }
    var currentStroke by remember { mutableStateOf<List<Offset>>(emptyList()) }
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    val strokeWidthPx = with(density) { 4.dp.toPx() }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
        ) {
            if (bitmap != null) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .onSizeChanged { canvasSize = it }
                        .graphicsLayer(
                            scaleX = scale,
                            scaleY = scale,
                            translationX = offset.x,
                            translationY = offset.y
                        )
                        .pointerInput(drawMode) {
                            if (drawMode) {
                                detectDragGestures(
                                    onDragStart = { start -> currentStroke = listOf(start) },
                                    onDrag = { change, _ ->
                                        currentStroke = currentStroke + change.position
                                        change.consume()
                                    },
                                    onDragEnd = {
                                        if (currentStroke.isNotEmpty()) strokes.add(currentStroke)
                                        currentStroke = emptyList()
                                    },
                                    onDragCancel = { currentStroke = emptyList() }
                                )
                            } else {
                                detectTransformGestures { _, pan, zoom, _ ->
                                    scale = (scale * zoom).coerceIn(1f, 5f)
                                    offset = if (scale > 1f) offset + pan else Offset.Zero
                                }
                            }
                        }
                ) {
                    Image(
                        bitmap = bitmap,
                        contentDescription = "Full Image",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize()
                    )
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        fun drawStroke(points: List<Offset>) {
                            if (points.isEmpty()) return
                            if (points.size == 1) {
                                drawCircle(
                                    color = Color(0xFFEF4444),
                                    radius = strokeWidthPx / 2f,
                                    center = points[0]
                                )
                                return
                            }
                            val path = Path().apply {
                                moveTo(points[0].x, points[0].y)
                                points.drop(1).forEach { lineTo(it.x, it.y) }
                            }
                            drawPath(
                                path = path,
                                color = Color(0xFFEF4444),
                                style = Stroke(width = strokeWidthPx)
                            )
                        }
                        strokes.forEach { drawStroke(it) }
                        drawStroke(currentStroke)
                    }
                }
            }

            // Tombol tutup (atas kiri, sekadar ikon agar area gambar luas)
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .statusBarsPadding()
                    .padding(16.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.55f))
                    .clickable(onClick = onDismiss)
                    .padding(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "Tutup",
                    tint = Color.White,
                    modifier = Modifier.size(20.dp)
                )
            }

            // Tombol aksi di BAWAH (sesuai permintaan, bukan di atas)
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(16.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color.Black.copy(alpha = 0.6f))
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                ImageViewerAction(
                    icon = Icons.Default.Brush,
                    label = "CORET",
                    active = drawMode,
                    onClick = {
                        drawMode = !drawMode
                        if (drawMode) {
                            scale = 1f
                            offset = Offset.Zero
                        }
                    }
                )
                ImageViewerAction(
                    icon = Icons.Default.RestartAlt,
                    label = "HAPUS",
                    enabled = strokes.isNotEmpty(),
                    onClick = { strokes.clear() }
                )
                ImageViewerAction(
                    icon = Icons.Default.Image,
                    label = "SIMPAN",
                    onClick = {
                        runCatching {
                            val savedOk = saveFileToGallery(context, file)
                            savedMsg = if (savedOk) "Tersimpan ke Galeri!" else "Gagal menyimpan"
                        }.onFailure {
                            savedMsg = "Gagal: ${it.message}"
                        }
                    }
                )
                if (onResend != null) {
                    ImageViewerAction(
                        icon = Icons.AutoMirrored.Filled.Send,
                        label = "KIRIM",
                        onClick = {
                            val annotated = rasterizeAnnotated(
                                context = context,
                                source = androidBitmap,
                                canvasSize = canvasSize,
                                strokes = strokes + listOfNotNull(currentStroke.takeIf { it.isNotEmpty() }),
                                strokeWidthPx = strokeWidthPx
                            )
                            if (annotated != null) {
                                savedMsg = "Mengirim gambar..."
                                onResend(annotated)
                                onDismiss()
                            } else {
                                savedMsg = "Gagal menyiapkan gambar"
                            }
                        }
                    )
                }
            }

            if (savedMsg != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(bottom = 96.dp)
                        .clip(SyndicShapes.Pill)
                        .background(Color.Black.copy(alpha = 0.85f))
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                ) {
                    Text(
                        text = savedMsg!!,
                        color = Color.White,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp
                    )
                }
            }
        }
    }
}

/**
 * Tombol aksi di dalam penampil gambar layar penuh (ikon + label kecil).
 */
@Composable
private fun ImageViewerAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit,
    active: Boolean = false,
    enabled: Boolean = true
) {
    val tint = when {
        !enabled -> Color(0xFF71717A)
        active -> Color(0xFF22C55E)
        else -> Color.White
    }
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = tint,
            modifier = Modifier.size(20.dp)
        )
        Spacer(modifier = Modifier.height(3.dp))
        Text(
            text = label,
            color = tint,
            fontFamily = FontFamily.Monospace,
            fontSize = 8.5.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

/**
 * Menggabungkan gambar + coretan menjadi satu bitmap lalu menyimpannya sebagai file JPEG
 * di cache, supaya bisa diunggah dan dikirim ulang sebagai pesan baru.
 */
private fun rasterizeAnnotated(
    context: Context,
    source: android.graphics.Bitmap?,
    canvasSize: IntSize,
    strokes: List<List<Offset>>,
    strokeWidthPx: Float
): File? {
    if (source == null || canvasSize.width <= 1 || canvasSize.height <= 1) return null
    return runCatching {
        val w = canvasSize.width
        val h = canvasSize.height
        val out = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(out)
        canvas.drawColor(android.graphics.Color.BLACK)

        // Gambar mengikuti pola ContentScale.Fit seperti yang tampil di layar.
        val s = min(w / source.width.toFloat(), h / source.height.toFloat())
        val dw = source.width * s
        val dh = source.height * s
        val left = (w - dw) / 2f
        val top = (h - dh) / 2f
        canvas.drawBitmap(
            source,
            null,
            android.graphics.RectF(left, top, left + dw, top + dh),
            android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)
        )

        val paint = android.graphics.Paint().apply {
            color = android.graphics.Color.parseColor("#EF4444")
            style = android.graphics.Paint.Style.STROKE
            strokeWidth = strokeWidthPx
            strokeCap = android.graphics.Paint.Cap.ROUND
            strokeJoin = android.graphics.Paint.Join.ROUND
            isAntiAlias = true
        }
        strokes.forEach { stroke ->
            if (stroke.size == 1) {
                canvas.drawCircle(stroke[0].x, stroke[0].y, strokeWidthPx / 2f, paint)
            } else if (stroke.size > 1) {
                val path = android.graphics.Path().apply {
                    moveTo(stroke[0].x, stroke[0].y)
                    stroke.drop(1).forEach { lineTo(it.x, it.y) }
                }
                canvas.drawPath(path, paint)
            }
        }

        val target = File(context.cacheDir, "annotated_${System.currentTimeMillis()}.jpg")
        target.outputStream().use { out.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, it) }
        target
    }.getOrNull()
}

private fun saveFileToGallery(context: Context, file: File): Boolean {
    return runCatching {
        val values = android.content.ContentValues().apply {
            put(android.provider.MediaStore.Images.Media.DISPLAY_NAME, "Syndic_${System.currentTimeMillis()}.jpg")
            put(android.provider.MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                put(android.provider.MediaStore.Images.Media.RELATIVE_PATH, android.os.Environment.DIRECTORY_PICTURES + "/SyndicMessenger")
            }
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
        if (uri != null) {
            resolver.openOutputStream(uri)?.use { output ->
                file.inputStream().use { input ->
                    input.copyTo(output)
                }
            }
            true
        } else {
            false
        }
    }.getOrDefault(false)
}

@Composable
fun ModernMessageBubble(
    api: SyndicApiClient,
    message: MessageItem,
    isMine: Boolean,
    currentUserId: String,
    peerName: String?,
    onReply: () -> Unit,
    onLongPress: () -> Unit,
    onMediaCached: () -> Unit,
    onError: (String) -> Unit,
    onRetry: ((MessageItem) -> Unit)? = null,
    isActionActive: Boolean = false,
    reaction: String? = null,
    onResendImage: ((File) -> Unit)? = null,
    isReplyFocused: Boolean = false,
    onQuotedClick: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val isPing = message.kind == "ping"
    val isMedia = message.kind == "media"
    val isVoice = message.kind == "voice"
    val isImageAttachment = isMedia && (
        message.mimeType?.substringBefore(';')?.startsWith("image/", ignoreCase = true) == true ||
            message.fileName?.substringAfterLast('.', "")?.lowercase() in
            setOf("jpg", "jpeg", "png", "heic", "heif", "gif")
        )
    val timeFormatted = remember(message.insertedAt) { formatTimestamp(message.insertedAt) }
    var previewUrl by remember(message.id) { mutableStateOf<String?>(null) }

    var offsetX by remember { mutableFloatStateOf(0f) }
    val animatedOffsetX by animateFloatAsState(
        targetValue = offsetX,
        animationSpec = spring(
            stiffness = Spring.StiffnessMediumLow,
            dampingRatio = Spring.DampingRatioNoBouncy
        ),
        label = "bubble_swipe_reply"
    )

    // Efek "hover" saat bubble ditahan: sedikit mengecil, dan membesar
    // sedikit saat bubble sedang aktif dipilih (menu aksi terbuka).
    var pressed by remember { mutableStateOf(false) }
    val bubbleScale by animateFloatAsState(
        targetValue = when {
            isActionActive || isReplyFocused -> 1.06f
            pressed -> 0.97f
            else -> 1f
        },
        animationSpec = spring(
            stiffness = Spring.StiffnessMediumLow,
            dampingRatio = Spring.DampingRatioMediumBouncy
        ),
        label = "bubble_press_scale"
    )

    val quoted = remember(message.body) { parseQuotedRef(message.body) }
    val actualBody = if (message.body.startsWith("[Balas ke:") && message.body.contains("]\n")) {
        message.body.substringAfterLast("]\n")
    } else {
        message.body
    }
    val containsUrl = remember(actualBody) { Regex("https?://\\S+", RegexOption.IGNORE_CASE).containsMatchIn(actualBody) }

    // Warna dan geometri bubble mengikuti arah pesan; efek interaksi tidak
    // mengubah permukaan percakapan.
    val bubbleShape: androidx.compose.ui.graphics.Shape = if (isMedia) {
        RoundedCornerShape(18.dp)
    } else {
        MessageBubbleTailShape(isMine)
    }

    val bubbleBrush = when {
        isPing -> GradientBrush.verticalGradient(colors = listOf(Color(0xFF3A3567), Color(0xFF202B4A)))
        isMine -> GradientBrush.verticalGradient(colors = listOf(Color(0xFF0A405A), Color(0xFF08364E)))
        else -> GradientBrush.verticalGradient(colors = listOf(Color(0xFF292B2D), Color(0xFF222426)))
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .zIndex(if (isActionActive || isReplyFocused) 1f else 0f)
            .offset { IntOffset(animatedOffsetX.roundToInt(), 0) }
            .pointerInput(message.id) {
                detectHorizontalDragGestures(
                    onDragEnd = {
                        if (offsetX > 60f) {
                            onReply()
                        }
                        offsetX = 0f
                    },
                    onHorizontalDrag = { _, dragAmount ->
                        offsetX = (offsetX + dragAmount).coerceIn(0f, 120f)
                    }
                )
            }
            .pointerInput(message.id + "_tap") {
                detectTapGestures(
                    onPress = {
                        pressed = true
                        tryAwaitRelease()
                        pressed = false
                    },
                    onTap = { if (!containsUrl) onReply() },
                    onLongPress = { onLongPress() }
                )
            }
            .padding(vertical = 4.dp),
        horizontalArrangement = if (isMine) Arrangement.End else Arrangement.Start,
        verticalAlignment = Alignment.Bottom
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 285.dp)
                .graphicsLayer(scaleX = bubbleScale, scaleY = bubbleScale)
                .then(if (isMedia) Modifier else Modifier.shadow(if (isActionActive || isReplyFocused) 16.dp else 0.dp, bubbleShape))
                .then(if (isMedia) Modifier else Modifier.clip(bubbleShape))
                .then(if (isMedia) Modifier else Modifier.background(bubbleBrush, shape = bubbleShape))
                .padding(horizontal = if (isMedia) 0.dp else 14.dp, vertical = if (isMedia) 0.dp else 10.dp)
        ) {
            if (quoted != null) {
                QuotedPreview(
                    api = api,
                    quoted = quoted,
                    isMine = isMine,
                    onClick = { if (quoted.messageId.isNotBlank()) onQuotedClick(quoted.messageId) },
                    label = when {
                        quoted.senderId.isNotEmpty() && quoted.senderId == currentUserId -> "You"
                        !peerName.isNullOrBlank() -> peerName
                        else -> ""
                    }
                )
                Spacer(modifier = Modifier.height(6.dp))
            }

            when {
                isPing -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.PriorityHigh,
                            contentDescription = "Ping",
                            tint = Color(0xFFDC2626),
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "PING !!!",
                            color = Color(0xFFDC2626),
                            fontWeight = FontWeight.Black,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 14.sp,
                            letterSpacing = 1.8.sp
                        )
                    }
                }

                isMedia -> {
                    MediaMessageContent(
                        api = api,
                        message = message,
                        isMine = isMine,
                        bubbleShape = bubbleShape,
                        onError = onError,
                        onCached = onMediaCached,
                        onResend = onResendImage
                    )
                }

                isVoice -> {
                    VoiceMessageContent(
                        api = api,
                        message = message,
                        isMine = isMine,
                        onError = onError,
                        onCached = onMediaCached
                    )
                }

                else -> if (containsUrl) {
                    UrlMessageText(text = actualBody, onOpenUrl = { previewUrl = it })
                } else {
                    Text(
                        text = actualBody,
                        color = Color.White,
                        fontSize = 16.sp,
                        lineHeight = 21.sp
                    )
                }
            }

            val metadataModifier = if (isImageAttachment) {
                // Keep the photo itself frameless. Only the metadata gets a
                // small footer surface, so time and delivery state stay attached
                // to the image as one measured LazyColumn item above the composer.
                Modifier
                    .align(Alignment.End)
                    .clip(RoundedCornerShape(bottomStart = 14.dp, bottomEnd = 14.dp))
                    .background(
                        GradientBrush.verticalGradient(
                            listOf(Color(0xE815263A), Color(0xF20B1421))
                        )
                    )
                    .padding(horizontal = 10.dp, vertical = 5.dp)
            } else {
                Modifier.align(Alignment.End).padding(top = 3.dp)
            }
            Row(
                modifier = metadataModifier,
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = if (isImageAttachment) Arrangement.End else Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = timeFormatted,
                    color = Color(0xFFB7C8DA),
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp
                )
                if (isMine) ReadStatusIndicator(message = message, onRetry = { onRetry?.invoke(message) })
            }

            // Badge reaksi singkat (sesi lokal) di sisi bawah bubble.
            if (!reaction.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(3.dp))
                Box(
                    modifier = Modifier
                        .align(if (isMine) Alignment.End else Alignment.Start)
                        .clip(SyndicShapes.Pill)
                        .background(SyndicColors.PureWhite)
                        .padding(horizontal = 7.dp, vertical = 1.dp)
                ) {
                    Text(text = reaction!!, fontSize = 12.sp)
                }
            }
        }
    }
    previewUrl?.let { url ->
        SandboxedWebPreviewDialog(url = url, onDismiss = { previewUrl = null })
    }
}

@Composable
private fun UrlMessageText(text: String, onOpenUrl: (String) -> Unit) {
    val linkedText = remember(text) {
        buildAnnotatedString {
            append(text)
            Regex("https?://[^\\s<>]+", RegexOption.IGNORE_CASE).findAll(text).forEach { match ->
                val safeUrl = match.value.trimEnd('.', ',', '!', '?', ')', ']', '}')
                if (safeUrl.isNotBlank()) {
                    addStyle(
                        SpanStyle(color = Color(0xFF20A8F8), textDecoration = TextDecoration.Underline),
                        match.range.first,
                        match.range.first + safeUrl.length
                    )
                    addStringAnnotation(
                        tag = "url",
                        annotation = safeUrl,
                        start = match.range.first,
                        end = match.range.first + safeUrl.length
                    )
                }
            }
        }
    }
    ClickableText(
        text = linkedText,
        style = TextStyle(color = Color.White, fontSize = 16.sp, lineHeight = 21.sp),
        onClick = { position ->
            linkedText.getStringAnnotations("url", position, position).firstOrNull()?.item?.let(onOpenUrl)
        }
    )
}

@Composable
private fun QuotedPreview(
    api: SyndicApiClient,
    quoted: QuotedRef,
    isMine: Boolean,
    onClick: () -> Unit,
    label: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 62.dp)
            .clip(RoundedCornerShape(15.dp))
            .background(Color(0xFF17191B))
            .clickable(enabled = quoted.messageId.isNotBlank(), onClick = onClick)
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .width(4.dp)
                .height(48.dp)
                .clip(SyndicShapes.Pill)
                .background(Color(0xFFFF8B70))
        )
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
            if (label.isNotEmpty()) {
                Text(
                    text = label,
                    color = Color(0xFFFF8B70),
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                    maxLines = 1
                )
                Spacer(modifier = Modifier.height(3.dp))
            }
            Text(
                text = when {
                    quoted.kind == "media" -> "[Foto] ${quoted.preview}"
                    quoted.kind == "voice" -> "[Pesan Suara] ${quoted.preview}"
                    quoted.kind == "ping" -> "PING!!!"
                    else -> quoted.preview
                },
                color = Color(0xFFE4E4E4),
                fontSize = 13.sp,
                maxLines = 2
            )
        }
        if (quoted.kind == "media" && quoted.mediaUrl != null) {
            Spacer(modifier = Modifier.width(10.dp))
            QuotedMediaThumb(api = api, quoted = quoted, modifier = Modifier.size(width = 66.dp, height = 54.dp))
        }
    }
}

/** Thumbnail kecil pratinjau foto yang dikutip; ambil dari cache lokal atau unduh sekali. */
@Composable
private fun QuotedMediaThumb(
    api: SyndicApiClient,
    quoted: QuotedRef,
    modifier: Modifier = Modifier
) {
    val url = quoted.mediaUrl ?: return
    var bitmap by remember(url) { mutableStateOf(thumbnailBitmapCache.get(url)) }

    LaunchedEffect(url) {
        if (bitmap == null) {
            val synthetic = MessageItem(
                id = "quote_${url.hashCode()}",
                circleId = "",
                senderId = "",
                kind = "media",
                body = quoted.preview,
                mediaUrl = url,
                mediaKey = quoted.mediaKey,
                mimeType = "image/jpeg",
                fileName = quoted.preview.ifBlank { "foto.jpg" },
                insertedAt = ""
            )
            api.downloadMediaToLocal(synthetic).onSuccess { file ->
                val bmp = withContext(Dispatchers.IO) {
                    runCatching { decodeThumbnail(file.absolutePath, 96) }.getOrNull()
                }
                if (bmp != null) {
                    thumbnailBitmapCache.put(url, bmp)
                    bitmap = bmp
                }
            }
        }
    }

    val bitmapAlpha by animateFloatAsState(
        targetValue = if (bitmap != null) 1f else 0f,
        animationSpec = tween(durationMillis = 140),
        label = "quoted_thumbnail_fade"
    )

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(SyndicColors.SurfaceElevated),
        contentAlignment = Alignment.Center
    ) {
        val bmp = bitmap
        if (bmp != null) {
            Image(
                bitmap = bmp,
                contentDescription = "Pratinjau foto",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = bitmapAlpha }
            )
        } else {
            Icon(
                imageVector = Icons.Default.Image,
                contentDescription = null,
                tint = SyndicColors.InkSubtle,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

/** Menu reaksi dan aksi independen yang disusun melengkung di sisi bubble. */
@Composable
fun MessageActionBar(
    isMine: Boolean,
    onReact: (String) -> Unit,
    onReply: () -> Unit,
    onCopy: () -> Unit,
    onInfo: () -> Unit,
    onDeleteForMe: () -> Unit,
    onDeleteForEveryone: () -> Unit,
    onDismiss: () -> Unit
) {
    var showEmojiPicker by remember { mutableStateOf(false) }
    if (showEmojiPicker) {
        Dialog(onDismissRequest = { showEmojiPicker = false }) {
            Column(Modifier.fillMaxWidth().clip(SyndicShapes.Sheet).background(SyndicColors.GlassStrong).padding(14.dp)) {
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
    Column(
        verticalArrangement = Arrangement.spacedBy(6.dp),
        horizontalAlignment = if (isMine) Alignment.Start else Alignment.End
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier.clip(SyndicShapes.Pill).background(Color(0xEE173759))
                    .clickable { showEmojiPicker = true }.padding(horizontal = 12.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Outlined.EmojiEmotions, null, tint = Color.White, modifier = Modifier.size(17.dp))
                    Text("Emoji", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        val actions = buildList {
            add(Triple(Icons.AutoMirrored.Filled.Reply, "Balas", onReply))
            add(Triple(Icons.Default.ContentCopy, "Salin", onCopy))
            add(Triple(Icons.Default.Info, "Info", onInfo))
            add(Triple(Icons.Default.Delete, "Hapus untuk saya", onDeleteForMe))
            if (isMine) {
                add(Triple(Icons.Default.DeleteForever, "Hapus untuk semua", onDeleteForEveryone))
            }
            add(Triple(Icons.Default.Close, "Tutup", onDismiss))
        }
        actions.forEachIndexed { index, (icon, label, action) ->
            val distanceFromCenter = minOf(index, actions.lastIndex - index)
            MessageActionButton(
                icon = icon,
                label = label,
                onClick = action,
                danger = label.startsWith("Hapus"),
                isMine = isMine,
                modifier = Modifier.offset(
                    x = (distanceFromCenter * 10 * if (isMine) 1f else -1f).dp
                )
            )
        }
    }
}

@Composable
private fun MessageActionButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit,
    danger: Boolean = false,
    isMine: Boolean,
    modifier: Modifier = Modifier
) {
    val tint = if (danger) Color(0xFFFF8B8B) else Color.White
    Row(
        modifier = modifier
            .shadow(5.dp, SyndicShapes.Pill)
            .clip(SyndicShapes.Pill)
            .background(Color(0xEE173759))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = if (isMine) Arrangement.Start else Arrangement.End
    ) {
        if (!isMine) {
            Text(
                text = label,
                color = tint,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Medium
            )
            Spacer(modifier = Modifier.width(10.dp))
        }
        Icon(imageVector = icon, contentDescription = label, tint = tint, modifier = Modifier.size(18.dp))
        if (isMine) {
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = label,
                color = tint,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Medium
            )
        }
    }
}

@Composable
private fun GalleryMediaThumbnail(
    api: SyndicApiClient,
    message: MessageItem,
    mediaUrl: String,
    mediaKey: String?,
    index: Int,
    onResend: ((File) -> Unit)?,
    modifier: Modifier = Modifier
) {
    val initialFile = if (index == 0) {
        message.localPath?.let(::File)?.takeIf { it.exists() }
    } else {
        null
    }
    var localFile by remember(mediaUrl, mediaKey, message.localPath) { mutableStateOf(initialFile) }
    var bitmap by remember(mediaUrl, mediaKey) {
        mutableStateOf(
            thumbnailBitmapCache.get(mediaUrl)
                ?: initialFile?.let { thumbnailBitmapCache.get(it.absolutePath) }
        )
    }
    var loading by remember(mediaUrl, mediaKey) { mutableStateOf(bitmap == null) }
    var showFullViewer by remember(mediaUrl, mediaKey) { mutableStateOf(false) }

    LaunchedEffect(mediaUrl, mediaKey) {
        val file = localFile ?: api.downloadMediaToLocal(
            message.copy(
                id = "${message.id}_gallery_$index",
                mediaUrl = mediaUrl,
                mediaKey = mediaKey,
                localPath = null
            )
        ).getOrElse {
            loading = false
            return@LaunchedEffect
        }.also { localFile = it }

        if (bitmap == null) {
            val decoded = withContext(Dispatchers.IO) {
                runCatching { decodeThumbnail(file.absolutePath, 640) }.getOrNull()
            }
            if (decoded != null) {
                thumbnailBitmapCache.put(file.absolutePath, decoded)
                thumbnailBitmapCache.put(mediaUrl, decoded)
                bitmap = decoded
            }
        }
        loading = false
    }

    val bitmapAlpha by animateFloatAsState(
        targetValue = if (bitmap != null) 1f else 0f,
        animationSpec = tween(durationMillis = 180),
        label = "gallery_thumbnail_fade"
    )

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(SyndicColors.SurfaceElevated)
            .clickable(enabled = localFile != null) { showFullViewer = true },
        contentAlignment = Alignment.Center
    ) {
        val currentBitmap = bitmap
        if (currentBitmap != null) {
            Image(
                bitmap = currentBitmap,
                contentDescription = message.fileName ?: "Foto",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = bitmapAlpha }
            )
        } else {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                if (loading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        color = SyndicColors.InkMuted,
                        strokeWidth = 2.dp
                    )
                } else {
                    Icon(
                        imageVector = Icons.Default.Image,
                        contentDescription = null,
                        tint = SyndicColors.InkMuted,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = if (loading) "MEMUAT..." else "GAGAL MEMUAT",
                    color = SyndicColors.InkMuted,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 9.sp
                )
            }
        }
    }

    if (showFullViewer && localFile != null) {
        FullScreenImageViewer(
            file = localFile!!,
            onDismiss = { showFullViewer = false },
            onResend = onResend
        )
    }
}

@Composable
private fun MediaMessageContent(
    api: SyndicApiClient,
    message: MessageItem,
    isMine: Boolean,
    bubbleShape: androidx.compose.ui.graphics.Shape,
    onError: (String) -> Unit,
    onCached: () -> Unit,
    onResend: ((File) -> Unit)? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val mime = message.mimeType.orEmpty()
    val fileName = message.fileName.orEmpty().lowercase()
    val isAudio = mime.startsWith("audio/")
    val isPdf = mime == "application/pdf" || fileName.endsWith(".pdf")
    val isGif = mime == "image/gif" || fileName.endsWith(".gif")
    val isImage = mime.startsWith("image/") || fileName.endsWith(".jpg") || fileName.endsWith(".jpeg") ||
        fileName.endsWith(".png") || fileName.endsWith(".gif") || fileName.endsWith(".heic") || fileName.endsWith(".heif")
    val isAllowedAttachment = AttachmentPolicy.allows(message.fileName.orEmpty(), mime) ||
        (message.mediaUrl?.contains(',') == true && mime.startsWith("image/"))
    val isUploading = message.id.startsWith("opt_")
    val mediaUrls = remember(message.mediaUrl) {
        message.mediaUrl?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() } ?: emptyList()
    }
    val mediaKeys = remember(message.mediaKey) {
        message.mediaKey?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() } ?: emptyList()
    }

    var localFile by remember(message.id, message.localPath) {
        mutableStateOf(message.localPath?.let { File(it) }?.takeIf { it.exists() })
    }
    var downloading by remember { mutableStateOf(false) }
    var showFullViewer by remember { mutableStateOf(false) }
    var showPdfViewer by remember { mutableStateOf(false) }

    LaunchedEffect(message.id) {
        if (isImage && mediaUrls.size <= 1 && localFile == null && message.mediaUrl != null && !isUploading) {
            downloading = true
            api.downloadMediaToLocal(message).onSuccess {
                localFile = it
            }
            downloading = false
        }
    }

    var bitmap by remember(localFile?.absolutePath) {
        mutableStateOf(localFile?.absolutePath?.let { thumbnailBitmapCache.get(it) })
    }

    LaunchedEffect(localFile?.absolutePath) {
        val file = localFile
        if (isImage && mediaUrls.size <= 1 && file != null && bitmap == null) {
            val path = file.absolutePath
            val cached = thumbnailBitmapCache.get(path)
            if (cached != null) {
                bitmap = cached
            } else {
                withContext(Dispatchers.IO) {
                    val bmp = runCatching {
                        decodeThumbnail(path, 640)
                    }.getOrNull()

                    if (bmp != null) {
                        thumbnailBitmapCache.put(path, bmp)
                        withContext(Dispatchers.Main) {
                            bitmap = bmp
                        }
                    }
                }
            }
        }
    }

    if (showFullViewer && localFile != null) {
        FullScreenImageViewer(
            file = localFile!!,
            onDismiss = { showFullViewer = false },
            onResend = onResend
        )
    }
    if (showPdfViewer && localFile != null) {
        PdfAttachmentPreviewDialog(file = localFile!!, onDismiss = { showPdfViewer = false })
    }

    if (isImage && mediaUrls.size > 1) {
        Box(
            modifier = Modifier
                .widthIn(max = 300.dp)
                .fillMaxWidth()
                .aspectRatio(0.84f)
                .clip(bubbleShape)
        ) {
            // Kartu foto bertingkat seperti album: kartu depan tajam, kartu
            // belakang hanya terlihat sebagai sisi kanan dan bawah yang bergeser.
            val stackDepth = (mediaUrls.size - 1).coerceAtMost(4)
            val pagerState = rememberPagerState(pageCount = { mediaUrls.size })
            repeat(stackDepth) { layer ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .offset(x = ((layer + 1) * 10).dp, y = ((layer + 1) * 7).dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(
                            when (layer % 3) {
                                0 -> Color(0xFF243B55)
                                1 -> Color(0xFF31506D)
                                else -> Color(0xFF182B42)
                            }
                        )
                )
            }
            HorizontalPager(
                state = pagerState,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(end = (stackDepth * 10).dp, bottom = (stackDepth * 7).dp),
                contentPadding = PaddingValues(0.dp),
                pageSpacing = 0.dp
            ) { pageIndex ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color(0xFF17263B))
                ) {
                    GalleryMediaThumbnail(
                        api = api,
                        message = message,
                        mediaUrl = mediaUrls[pageIndex],
                        mediaKey = mediaKeys.getOrNull(pageIndex),
                        index = pageIndex,
                        onResend = onResend,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }

            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(12.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color.Black.copy(alpha = 0.68f))
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Text(
                    text = "${pagerState.currentPage + 1}/${mediaUrls.size}",
                    color = Color.White,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold
                )
            }
        }
        return
    }

    val currentBitmap = bitmap
    val bitmapAlpha by animateFloatAsState(
        targetValue = if (currentBitmap != null) 1f else 0f,
        animationSpec = tween(durationMillis = 180),
        label = "media_thumbnail_fade"
    )
    Box(
        modifier = Modifier
            .widthIn(max = 248.dp)
            .fillMaxWidth()
            .then(if (isImage) Modifier.aspectRatio(0.84f) else Modifier.wrapContentHeight())
            .clip(bubbleShape)
            .clickable(enabled = isImage && !(isUploading && currentBitmap == null)) {
                if (!isUploading) {
                    scope.launch {
                        val file = localFile ?: run {
                            downloading = true
                            val res = api.downloadMediaToLocal(message)
                            downloading = false
                            res.getOrElse {
                                onError("Gagal mengunduh: ${it.message}")
                                return@launch
                            }
                        }
                        localFile = file
                        onCached()
                        showFullViewer = true
                    }
                }
            }
    ) {
        if (!isImage && !isUploading) {
            Row(
                modifier = Modifier.fillMaxWidth().heightIn(min = if (isAudio) 56.dp else 82.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0xFF20344C))
                    .clickable(enabled = isAllowedAttachment) {
                        scope.launch {
                            val file = localFile ?: api.downloadMediaToLocal(message).getOrElse {
                                onError("Gagal mengunduh lampiran: ${it.message}")
                                return@launch
                            }
                            localFile = file
                            onCached()
                            if (isPdf) {
                                showPdfViewer = true
                            } else {
                                val safeMime = AttachmentPolicy.normalize(message.fileName.orEmpty(), mime)
                                if (safeMime == null) {
                                    onError("Format lampiran ini tidak didukung.")
                                } else {
                                    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                                    val intent = Intent(Intent.ACTION_VIEW).setDataAndType(uri, safeMime)
                                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    runCatching { context.startActivity(intent) }
                                        .onFailure { onError("Tidak ada aplikasi untuk membuka lampiran ini.") }
                                }
                            }
                        }
                    }
                    .padding(
                        horizontal = if (isAudio) 12.dp else 16.dp,
                        vertical = if (isAudio) 9.dp else 14.dp
                    ),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(if (isAudio) 36.dp else 44.dp)
                        .clip(RoundedCornerShape(13.dp))
                        .background(Color(0xFF315374)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        if (isAudio) Icons.Default.AudioFile else Icons.Default.InsertDriveFile,
                        null,
                        tint = Color(0xFFCDE4FF),
                        modifier = Modifier.size(23.dp)
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(message.fileName?.takeIf { it.isNotBlank() } ?: "Lampiran", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    Spacer(Modifier.height(3.dp))
                    Text(
                        if (!isAllowedAttachment) "FORMAT TIDAK DIDUKUNG" else if (isPdf) "PDF · PRATINJAU" else mime.ifBlank { "FILE" }.uppercase(),
                        color = if (isAllowedAttachment) Color(0xFFA9C4E0) else Color(0xFFFF8290),
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace
                    )
                }
                Icon(
                    if (isPdf) Icons.Default.InsertDriveFile else Icons.AutoMirrored.Filled.Send,
                    null,
                    tint = if (isAllowedAttachment) Color(0xFF9BCBFF) else Color(0xFFFF8290),
                    modifier = Modifier.size(18.dp)
                )
            }
        } else if (isGif && localFile != null) {
            AnimatedGifAttachment(file = localFile!!, modifier = Modifier.fillMaxSize())
        } else if (currentBitmap != null) {
            Image(
                bitmap = currentBitmap,
                contentDescription = message.fileName ?: "Image",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = bitmapAlpha }
            )
        } else if (isImage && !isUploading) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(SyndicColors.SurfaceElevated),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    if (downloading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(22.dp),
                            color = SyndicColors.InkMuted,
                            strokeWidth = 2.dp
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                    } else {
                        Icon(
                            imageVector = Icons.Default.Image,
                            contentDescription = null,
                            tint = SyndicColors.InkMuted,
                            modifier = Modifier.size(24.dp)
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                    }
                    Text(
                        text = if (downloading) "MEMUAT FOTO..." else "FOTO BELUM TERSEDIA",
                        color = SyndicColors.InkMuted,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }

        // Keep the cached preview visible, but place upload feedback above it.
        // The old mutually exclusive branch was skipped whenever a local
        // thumbnail was already decoded, making uploads look finished.
        if (isUploading) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(bubbleShape)
                    .background(Color.Black.copy(alpha = 0.56f)),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(12.dp)
                ) {
                    Text(
                        text = "MENGUNGGAH...",
                        color = Color.White,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.2.sp
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    LinearProgressIndicator(
                        modifier = Modifier
                            .width(110.dp)
                            .height(3.dp),
                        color = Color(0xFF65B8FF),
                        trackColor = Color.White.copy(alpha = 0.25f)
                    )
                }
            }
        }
    }
}

@Composable
private fun AnimatedGifAttachment(file: File, modifier: Modifier = Modifier) {
    var drawable by remember(file.absolutePath) { mutableStateOf<android.graphics.drawable.Drawable?>(null) }
    LaunchedEffect(file.absolutePath) {
        drawable = withContext(Dispatchers.IO) {
            runCatching {
                ImageDecoder.decodeDrawable(ImageDecoder.createSource(file))
            }.getOrNull()
        }
    }
    val animated = drawable as? AnimatedImageDrawable
    DisposableEffect(animated) {
        animated?.start()
        onDispose { animated?.stop() }
    }
    AndroidView(
        modifier = modifier,
        factory = { context ->
            ImageView(context).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                setBackgroundColor(android.graphics.Color.rgb(34, 36, 38))
            }
        },
        update = { view -> view.setImageDrawable(drawable) }
    )
}

@Composable
private fun VoiceMessageContent(
    api: SyndicApiClient,
    message: MessageItem,
    isMine: Boolean,
    onError: (String) -> Unit,
    onCached: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val isUploading = message.id.startsWith("opt_")
    val durationMs = message.durationMs.coerceAtLeast(0)
    // Fallback waveform datar bila metadata tidak punya sampel (mis. dari perangkat lain).
    val waveform = remember(message.id) {
        message.waveform.ifEmpty { List(40) { 18 } }
    }

    var localFile by remember(message.id, message.localPath) {
        mutableStateOf(message.localPath?.let { File(it) }?.takeIf { it.exists() })
    }
    var downloading by remember { mutableStateOf(false) }

    val playingId by SyndicVoicePlayer.playingMessageId.collectAsState()
    val currentId by SyndicVoicePlayer.currentMessageId.collectAsState()
    val positionMs by SyndicVoicePlayer.positionMs.collectAsState()
    val isPlaying = playingId == message.id
    // Pesan ini adalah pemutar aktif (sedang berbunyi atau terjeda) → tampilkan progres.
    val isCurrent = currentId == message.id

    LaunchedEffect(message.id) {
        if (localFile == null && !isUploading && message.voiceStorageKey != null) {
            downloading = true
            api.downloadVoiceToLocal(message)
                .onSuccess {
                    localFile = it
                    onCached()
                }
                .onFailure { onError("Gagal memuat voice: ${it.message}") }
            downloading = false
        }
    }

    // Progres putar (0..1). Tetap terlihat saat terjeda lewat currentMessageId.
    val progress = if (isCurrent && durationMs > 0) {
        (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }

    val playedColor = if (isMine) SyndicColors.PureWhite else SyndicColors.PureBlack
    val unplayedColor = if (isMine) SyndicColors.PureWhite.copy(alpha = 0.35f) else SyndicColors.InkSubtle
    val buttonBg = if (isMine) SyndicColors.PureWhite else SyndicColors.PureBlack
    val buttonFg = if (isMine) SyndicColors.PureBlack else SyndicColors.PureWhite

    Row(
        modifier = Modifier
            .width(228.dp)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Tombol play / jeda
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(buttonBg)
                .clickable(enabled = !isUploading && !downloading) {
                    val file = localFile
                    if (file != null) {
                        SyndicVoicePlayer.play(context, message.id, file)
                    } else {
                        scope.launch {
                            downloading = true
                            api.downloadVoiceToLocal(message)
                                .onSuccess {
                                    localFile = it
                                    onCached()
                                    SyndicVoicePlayer.play(context, message.id, it)
                                }
                                .onFailure { onError("Gagal memuat voice: ${it.message}") }
                            downloading = false
                        }
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            if (downloading || isUploading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    color = buttonFg,
                    strokeWidth = 2.dp
                )
            } else {
                Icon(
                    imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                    contentDescription = if (isPlaying) "Jeda" else "Putar",
                    tint = buttonFg,
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        SyndicVoiceWaveform(
            waveform = waveform,
            progress = progress,
            playedColor = playedColor,
            unplayedColor = unplayedColor,
            playhead = isCurrent,
            // Scrub hanya untuk pesan yang sedang dimuat, agar tidak menyentuh
            // pemutar pesan lain.
            onSeek = if (isCurrent && durationMs > 0) {
                { fraction -> SyndicVoicePlayer.seekTo((fraction * durationMs).toLong()) }
            } else {
                null
            },
            modifier = Modifier
                .weight(1f)
                .height(30.dp)
        )

        Text(
            text = formatVoiceDuration(if (isCurrent) positionMs.toInt() else durationMs),
            color = if (isMine) SyndicColors.Ash else SyndicColors.InkSubtle,
            fontFamily = FontFamily.Monospace,
            fontSize = 10.sp
        )
    }
}

@Composable
fun MessageInfoDialog(
    message: MessageItem,
    onDismiss: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .shadow(10.dp, SyndicShapes.Sheet)
                .clip(SyndicShapes.Sheet)
                .background(SyndicColors.PureWhite)
                .padding(20.dp)
        ) {
            Text(
                text = "INFORMASI PESAN",
                color = SyndicColors.PureBlack,
                fontWeight = FontWeight.Bold,
                fontSize = 13.sp,
                letterSpacing = 1.5.sp
            )
            Spacer(modifier = Modifier.height(14.dp))
            SyndicDivider()
            Spacer(modifier = Modifier.height(14.dp))

            InfoRow(label = "TIPE", value = message.kind.uppercase())
            Spacer(modifier = Modifier.height(8.dp))
            InfoRow(label = "WAKTU KIRIM", value = message.insertedAt)
            Spacer(modifier = Modifier.height(8.dp))
            InfoRow(label = "STATUS DITERIMA", value = if (message.deliveredAt != null && message.deliveredAt != "failed") message.deliveredAt else "Menunggu pengiriman")
            Spacer(modifier = Modifier.height(8.dp))
            InfoRow(label = "STATUS DIBACA", value = message.readAt ?: "Belum dibaca")
            Spacer(modifier = Modifier.height(8.dp))
            InfoRow(label = "ID PESAN", value = message.id)

            Spacer(modifier = Modifier.height(18.dp))
            SyndicOutlinedButton(
                text = "TUTUP",
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
fun InfoRow(label: String, value: String) {
    Column {
        Text(
            text = label,
            color = SyndicColors.InkMuted,
            fontFamily = FontFamily.Monospace,
            fontSize = 9.5.sp,
            fontWeight = FontWeight.Bold
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = value,
            color = SyndicColors.PureBlack,
            fontFamily = FontFamily.Monospace,
            fontSize = 11.5.sp
        )
    }
}
