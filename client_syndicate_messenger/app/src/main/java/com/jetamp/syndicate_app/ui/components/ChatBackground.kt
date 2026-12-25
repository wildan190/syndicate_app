package com.jetamp.syndicate_app.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp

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
