package com.jetamp.syndicate_app.ui.components.chat

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.jetamp.syndicate_app.data.MessageItem
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/** Owns chat-list positioning and IME coordination, independent of chat visuals. */
@Stable
class ChatRoomScrollController(
    private val listState: LazyListState,
    private val density: Density,
    private val anticipatedImeHeightPx: Int
) {
    var initialPositionApplied by mutableStateOf(false)
        private set

    var pendingKeyboardOpen by mutableStateOf(false)
        private set

    var viewportHeightPx by mutableIntStateOf(0)
        private set

    private var listBounds by mutableStateOf<Rect?>(null)
    private var composerBounds by mutableStateOf<Rect?>(null)
    private val bubbleBounds = mutableStateMapOf<String, Rect>()
    private var previousMessageCount = 0
    private var previousLastMessageId: String? = null
    private var keyboardWasVisible = false

    fun onListSizeChanged(heightPx: Int) {
        viewportHeightPx = heightPx
    }

    fun onListPositioned(coordinates: LayoutCoordinates) {
        listBounds = coordinates.boundsInRoot()
    }

    fun onComposerPositioned(coordinates: LayoutCoordinates) {
        composerBounds = coordinates.boundsInRoot()
    }

    fun onBubblePositioned(id: String, coordinates: LayoutCoordinates) {
        bubbleBounds[id] = coordinates.boundsInRoot()
    }

    fun onBubbleDisposed(id: String) {
        bubbleBounds.remove(id)
    }

    fun bubbleBounds(id: String): Rect? = bubbleBounds[id]

    fun messageListBottomPadding(imeBottomPx: Int): Dp = with(density) {
        (composerBounds?.height ?: 0f).toDp() +
            maxOf(imeBottomPx, if (pendingKeyboardOpen) anticipatedImeHeightPx else 0).toDp() + 24.dp
    }

    suspend fun initialize(messages: List<MessageItem>) {
        if (initialPositionApplied) return
        while (listBounds == null || composerBounds == null || listState.layoutInfo.viewportSize.height <= 0) {
            androidx.compose.runtime.withFrameNanos { }
        }
        messages.lastIndex.takeIf { it >= 0 }?.let { placeTail(it, messages.size, messages[it].id) }
        previousMessageCount = messages.size
        previousLastMessageId = messages.lastOrNull()?.id
        initialPositionApplied = true
    }

    suspend fun prepareForKeyboard(lastIndex: Int, lastMessageId: String?, imeBottomPx: Int) {
        if (lastIndex < 0) return
        val reserveIme = if (imeBottomPx == 0) anticipatedImeHeightPx else 0
        pendingKeyboardOpen = reserveIme > 0
        androidx.compose.runtime.withFrameNanos { }
        lastMessageId?.let { placeTail(lastIndex, lastIndex + 1, it, extraBottomPx = reserveIme) }
    }

    suspend fun onMessagesChanged(
        messages: List<MessageItem>,
        currentUserId: String,
        actionActive: Boolean,
        replyThreadActive: Boolean
    ) {
        val lastMessage = messages.lastOrNull()
        val tailChanged = lastMessage != null && lastMessage.id != previousLastMessageId
        val ownTailChanged = tailChanged && lastMessage?.senderId == currentUserId
        val optimisticReplaced =
            messages.size == previousMessageCount &&
                previousLastMessageId?.startsWith("opt_") == true &&
                lastMessage?.id?.startsWith("opt_") == false &&
                lastMessage?.senderId == currentUserId

        if (!initialPositionApplied) {
            previousMessageCount = messages.size
            previousLastMessageId = lastMessage?.id
            return
        }
        if (!actionActive && !replyThreadActive && tailChanged && !optimisticReplaced) {
            val lastIndex = messages.lastIndex
            val visibleLastIndex = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
            val wasAtBottom = visibleLastIndex >= previousMessageCount - 3
            if (lastIndex >= 0 && (wasAtBottom || ownTailChanged)) {
                lastMessage?.id?.let { placeTail(lastIndex, messages.size, it) }
            }
        }
        previousMessageCount = messages.size
        previousLastMessageId = lastMessage?.id
    }

    suspend fun onImeVisibilityChanged(
        visible: Boolean,
        initialMessagesReady: Boolean,
        lastIndex: Int,
        lastMessageId: String?,
        replyActive: Boolean,
        actionActive: Boolean,
        replyThreadActive: Boolean
    ) {
        if (!visible) {
            pendingKeyboardOpen = false
            if (keyboardWasVisible) {
                keyboardWasVisible = false
                delay(120)
                androidx.compose.runtime.withFrameNanos { }
                if (initialMessagesReady && !replyActive && !actionActive && !replyThreadActive && lastIndex >= 0) {
                    lastMessageId?.let { placeTail(lastIndex, lastIndex + 1, it) }
                }
            }
            return
        }

        keyboardWasVisible = true
        if (!pendingKeyboardOpen || !initialMessagesReady || replyActive) return
        delay(260)
        pendingKeyboardOpen = false
        androidx.compose.runtime.withFrameNanos { }
        val visibleLastIndex = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
        if (lastIndex >= 0 && visibleLastIndex >= lastIndex - 2 && !actionActive && !replyThreadActive) {
            lastMessageId?.let { placeTail(lastIndex, lastIndex + 1, it) }
        }
    }

    suspend fun centerOnMessage(index: Int) {
        if (index < 0) return
        listState.animateScrollToItem(index, scrollOffset = -(viewportHeightPx / 2).coerceAtLeast(0))
    }

    private suspend fun placeTail(
        lastIndex: Int,
        messageCount: Int,
        lastMessageId: String,
        extraBottomPx: Int = 0
    ) {
        if (lastIndex < 0) return
        if (com.jetamp.syndicate_app.BuildConfig.DEBUG) {
            android.util.Log.d(
                "SyndicScroll",
                "place begin index=$lastIndex count=$messageCount first=${listState.firstVisibleItemIndex}:${listState.firstVisibleItemScrollOffset}"
            )
        }
        var item = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == lastIndex }
        if (item == null) {
            listState.scrollToItem(lastIndex)
            androidx.compose.runtime.withFrameNanos { }
            item = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == lastIndex } ?: return
        }
        val listTop = listBounds?.top ?: return
        val composerTop = composerBounds?.top ?: return
        val safeBottom = composerTop - listTop - extraBottomPx - with(density) { 10.dp.toPx() }
        if (safeBottom <= 0f) return

        // LazyList offsets use the padded viewport origin; convert root-space
        // geometry by subtracting its negative start offset.
        val targetOffset = (item.size - safeBottom).roundToInt() - listState.layoutInfo.viewportStartOffset
        if (com.jetamp.syndicate_app.BuildConfig.DEBUG) {
            android.util.Log.d(
                "SyndicScroll",
                "place target index=$lastIndex itemSize=${item.size} viewportStart=${listState.layoutInfo.viewportStartOffset} listHeight=$viewportHeightPx listTop=$listTop composerTop=$composerTop reserve=$extraBottomPx safeBottom=$safeBottom offset=$targetOffset"
            )
        }
        listState.scrollToItem(lastIndex, scrollOffset = targetOffset)
        androidx.compose.runtime.withFrameNanos { }
        androidx.compose.runtime.withFrameNanos { }
        val bubbleBottom = bubbleBounds[lastMessageId]?.bottom ?: return
        val actualComposerTop = composerBounds?.top ?: return
        val correction = bubbleBottom - actualComposerTop + with(density) { 10.dp.toPx() }
        if (com.jetamp.syndicate_app.BuildConfig.DEBUG) {
            android.util.Log.d(
                "SyndicScroll",
                "place verify index=$lastIndex bubbleBottom=$bubbleBottom composerTop=$actualComposerTop correction=$correction first=${listState.firstVisibleItemIndex}:${listState.firstVisibleItemScrollOffset}"
            )
        }
        if (correction > 1f) listState.scrollBy(correction)
    }
}
