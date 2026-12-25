package com.jetamp.syndicate_app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp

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
