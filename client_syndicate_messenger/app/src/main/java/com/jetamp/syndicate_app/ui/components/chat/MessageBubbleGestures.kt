package com.jetamp.syndicate_app.ui.components.chat

import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.input.pointer.pointerInput

fun Modifier.tapToReplyAndHold(
    key: Any,
    onReply: () -> Unit,
    onLongPress: () -> Unit
): Modifier = composed {
    val currentOnReply by rememberUpdatedState(onReply)
    val currentOnLongPress by rememberUpdatedState(onLongPress)

    pointerInput(key) {
        detectTapGestures(
            onTap = { currentOnReply() },
            onLongPress = { currentOnLongPress() }
        )
    }
}

fun Modifier.swipeToReply(
    key: Any,
    onReply: () -> Unit,
    onOffsetChanged: (Float) -> Unit
): Modifier = composed {
    val currentOnReply by rememberUpdatedState(onReply)
    val currentOnOffsetChanged by rememberUpdatedState(onOffsetChanged)

    pointerInput(key) {
        var dragOffset = 0f
        detectHorizontalDragGestures(
            onDragEnd = {
                if (dragOffset > 45f) {
                    currentOnReply()
                }
                dragOffset = 0f
                currentOnOffsetChanged(0f)
            },
            onHorizontalDrag = { change, dragAmount ->
                if (dragAmount > 1f || dragOffset > 0f) {
                    change.consume()
                    dragOffset = (dragOffset + dragAmount).coerceIn(0f, 100f)
                    currentOnOffsetChanged(dragOffset)
                }
            }
        )
    }
}
