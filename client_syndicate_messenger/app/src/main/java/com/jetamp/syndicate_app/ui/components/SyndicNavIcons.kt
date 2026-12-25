package com.jetamp.syndicate_app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp

/**
 * Bespoke architectural geometric icons (0.dp radius, clean line-art without boxes)
 * designed exclusively for Syndic's BlackBerry-inspired monochrome navbar.
 */
@Composable
fun SyndicRelayIcon(color: Color, active: Boolean, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(20.dp)) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = if (active) 2.dp.toPx() else 1.5.dp.toPx(), cap = StrokeCap.Square, join = StrokeJoin.Miter)

        drawLine(color, Offset(w * 0.30f, h * 0.14f), Offset(w * 0.90f, h * 0.14f), strokeWidth = stroke.width)
        drawLine(color, Offset(w * 0.90f, h * 0.14f), Offset(w * 0.90f, h * 0.66f), strokeWidth = stroke.width)

        val path = Path().apply {
            moveTo(w * 0.10f, h * 0.28f)
            lineTo(w * 0.76f, h * 0.28f)
            lineTo(w * 0.76f, h * 0.76f)
            lineTo(w * 0.34f, h * 0.76f)
            lineTo(w * 0.16f, h * 0.90f)
            lineTo(w * 0.16f, h * 0.76f)
            lineTo(w * 0.10f, h * 0.76f)
            close()
        }
        drawPath(path, color = color, style = stroke)
        drawLine(color, Offset(w * 0.26f, h * 0.52f), Offset(w * 0.60f, h * 0.52f), strokeWidth = stroke.width)
    }
}

@Composable
fun SyndicPinMatrixIcon(color: Color, active: Boolean, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(20.dp)) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = if (active) 2.dp.toPx() else 1.5.dp.toPx(), cap = StrokeCap.Square, join = StrokeJoin.Miter)

        // Clean 2x2 PIN dots / keycaps without distracting outer boxes
        val cell = w * 0.22f
        val positions = listOf(
            Offset(w * 0.22f, h * 0.22f),
            Offset(w * 0.56f, h * 0.22f),
            Offset(w * 0.22f, h * 0.56f),
            Offset(w * 0.56f, h * 0.56f)
        )
        positions.forEach { pos ->
            drawRect(color = color, topLeft = pos, size = Size(cell, cell), style = stroke)
        }
    }
}

@Composable
fun SyndicFeedBroadcastIcon(color: Color, active: Boolean, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(20.dp)) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = if (active) 2.dp.toPx() else 1.5.dp.toPx(), cap = StrokeCap.Square, join = StrokeJoin.Miter)

        // Clean editorial broadcast lines without outer frame boxes
        drawLine(color, Offset(w * 0.14f, h * 0.22f), Offset(w * 0.86f, h * 0.22f), strokeWidth = stroke.width)

        val pulse = Path().apply {
            moveTo(w * 0.14f, h * 0.50f)
            lineTo(w * 0.34f, h * 0.50f)
            lineTo(w * 0.44f, h * 0.32f)
            lineTo(w * 0.54f, h * 0.68f)
            lineTo(w * 0.64f, h * 0.50f)
            lineTo(w * 0.86f, h * 0.50f)
        }
        drawPath(pulse, color = color, style = stroke)
        drawLine(color, Offset(w * 0.14f, h * 0.78f), Offset(w * 0.86f, h * 0.78f), strokeWidth = stroke.width)
    }
}

@Composable
fun SyndicIdentityCrestIcon(color: Color, active: Boolean, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(20.dp)) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = if (active) 2.dp.toPx() else 1.5.dp.toPx(), cap = StrokeCap.Square, join = StrokeJoin.Miter)

        // Clean geometric user crest without outer framing box
        val diamond = Path().apply {
            moveTo(w * 0.50f, h * 0.16f)
            lineTo(w * 0.72f, h * 0.38f)
            lineTo(w * 0.50f, h * 0.60f)
            lineTo(w * 0.28f, h * 0.38f)
            close()
        }
        drawPath(diamond, color = color, style = stroke)

        // Clean shoulder plinth lines
        drawLine(color, Offset(w * 0.20f, h * 0.82f), Offset(w * 0.80f, h * 0.82f), strokeWidth = stroke.width)
        drawLine(color, Offset(w * 0.32f, h * 0.70f), Offset(w * 0.68f, h * 0.70f), strokeWidth = stroke.width)
    }
}

@Composable
fun SyndicHeartIcon(color: Color, filled: Boolean, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(18.dp)) {
        val w = size.width
        val h = size.height
        val path = Path().apply {
            moveTo(w * 0.50f, h * 0.86f)
            lineTo(w * 0.10f, h * 0.44f)
            lineTo(w * 0.10f, h * 0.24f)
            lineTo(w * 0.30f, h * 0.12f)
            lineTo(w * 0.50f, h * 0.28f)
            lineTo(w * 0.70f, h * 0.12f)
            lineTo(w * 0.90f, h * 0.24f)
            lineTo(w * 0.90f, h * 0.44f)
            close()
        }
        if (filled) {
            drawPath(path, color = color, style = Fill)
        } else {
            drawPath(
                path,
                color = color,
                style = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Square, join = StrokeJoin.Miter)
            )
        }
    }
}

@Composable
fun SyndicCommentDirectIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(18.dp)) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Square, join = StrokeJoin.Miter)
        val path = Path().apply {
            moveTo(w * 0.12f, h * 0.16f)
            lineTo(w * 0.88f, h * 0.16f)
            lineTo(w * 0.88f, h * 0.72f)
            lineTo(w * 0.42f, h * 0.72f)
            lineTo(w * 0.20f, h * 0.88f)
            lineTo(w * 0.20f, h * 0.72f)
            lineTo(w * 0.12f, h * 0.72f)
            close()
        }
        drawPath(path, color = color, style = stroke)
        drawLine(color, Offset(w * 0.30f, h * 0.38f), Offset(w * 0.70f, h * 0.38f), strokeWidth = stroke.width)
        drawLine(color, Offset(w * 0.30f, h * 0.54f), Offset(w * 0.56f, h * 0.54f), strokeWidth = stroke.width)
    }
}

@Composable
fun SyndicShareRelayIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(18.dp)) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Square, join = StrokeJoin.Miter)
        val arrow = Path().apply {
            moveTo(w * 0.12f, h * 0.20f)
            lineTo(w * 0.88f, h * 0.50f)
            lineTo(w * 0.12f, h * 0.80f)
            lineTo(w * 0.28f, h * 0.50f)
            close()
        }
        drawPath(arrow, color = color, style = stroke)
        drawLine(color, Offset(w * 0.28f, h * 0.50f), Offset(w * 0.62f, h * 0.50f), strokeWidth = stroke.width)
    }
}

@Composable
fun SyndicConciergeBellIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(20.dp)) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Square, join = StrokeJoin.Miter)

        // Top button / plunger
        drawLine(color, Offset(w * 0.42f, h * 0.12f), Offset(w * 0.58f, h * 0.12f), strokeWidth = stroke.width)
        drawLine(color, Offset(w * 0.50f, h * 0.12f), Offset(w * 0.50f, h * 0.28f), strokeWidth = stroke.width)

        // Bell Dome (sharp 0.dp geometric dome)
        val dome = Path().apply {
            moveTo(w * 0.14f, h * 0.70f)
            lineTo(w * 0.22f, h * 0.42f)
            lineTo(w * 0.50f, h * 0.28f)
            lineTo(w * 0.78f, h * 0.42f)
            lineTo(w * 0.86f, h * 0.70f)
            close()
        }
        drawPath(dome, color = color, style = stroke)

        // Bottom stand / base
        drawLine(color, Offset(w * 0.10f, h * 0.70f), Offset(w * 0.90f, h * 0.70f), strokeWidth = stroke.width)
        drawLine(color, Offset(w * 0.06f, h * 0.82f), Offset(w * 0.94f, h * 0.82f), strokeWidth = stroke.width)
    }
}
