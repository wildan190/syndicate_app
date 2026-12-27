package com.jetamp.syndicate_app.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.emoji2.emojipicker.EmojiPickerView
import android.view.ContextThemeWrapper
import com.jetamp.syndicate_app.R

/** AndroidX's maintained emoji catalog and picker, shared by compose input and reactions. */
@Composable
fun SyndicEmojiPicker(
    modifier: Modifier = Modifier,
    onEmojiPicked: (String) -> Unit
) {
    AndroidView(
        factory = { context ->
            EmojiPickerView(ContextThemeWrapper(context, R.style.Theme_Syndic_EmojiPicker)).apply {
                emojiGridColumns = 8
                setBackgroundColor(android.graphics.Color.rgb(16, 29, 48))
                setOnEmojiPickedListener { picked -> onEmojiPicked(picked.emoji) }
            }
        },
        modifier = modifier
    )
}
