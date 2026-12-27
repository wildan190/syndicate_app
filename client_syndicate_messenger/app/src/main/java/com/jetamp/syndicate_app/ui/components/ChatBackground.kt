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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

/** Smooth aurora backdrop without outlines, waves, or decorative strokes. */
@Composable
fun SyndicLuxuryChatBackground(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val transition = rememberInfiniteTransition(label = "aurora_background")
    val drift = transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 18000, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "aurora_drift"
    )

    Box(modifier = modifier.fillMaxSize()) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val cyanCenter = Offset(w * (0.2f + drift.value * 0.32f), h * 0.56f)
            val blueCenter = Offset(w * (0.8f - drift.value * 0.2f), h * 0.74f)
            drawRect(Color(0xFF030914))
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color(0x9900B9B5), Color(0x44005D7C), Color.Transparent),
                    center = cyanCenter,
                    radius = w * 0.78f
                ),
                radius = w * 0.78f,
                center = cyanCenter
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color(0x774B35C7), Color(0x443043B6), Color.Transparent),
                    center = blueCenter,
                    radius = w * 0.74f
                ),
                radius = w * 0.74f,
                center = blueCenter
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color(0x66367DFF), Color.Transparent),
                    center = Offset(w * 0.68f, h * 0.3f),
                    radius = w * 0.58f
                ),
                radius = w * 0.58f,
                center = Offset(w * 0.68f, h * 0.3f)
            )
        }
        content()
    }
}
