@file:OptIn(ExperimentalLayoutApi::class)

package com.jetamp.syndicate_app.ui.screens

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.Image
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import android.view.HapticFeedbackConstants
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.hazeEffect
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import com.jetamp.syndicate_app.data.CircleItem
import com.jetamp.syndicate_app.data.ContactUser
import com.jetamp.syndicate_app.data.MessageItem
import com.jetamp.syndicate_app.data.SyndicApiClient
import com.jetamp.syndicate_app.data.SyndicChatSounds
import com.jetamp.syndicate_app.data.UserProfile
import com.jetamp.syndicate_app.ui.components.DateHeaderItem
import com.jetamp.syndicate_app.ui.components.Camera2CaptureDialog
import com.jetamp.syndicate_app.ui.components.MessageInfoDialog
import com.jetamp.syndicate_app.ui.components.ModernChatInputBar
import com.jetamp.syndicate_app.ui.components.ModernMessageBubble
import com.jetamp.syndicate_app.ui.components.ReplyThreadDialog
import com.jetamp.syndicate_app.ui.components.SyndicLuxuryChatBackground
import com.jetamp.syndicate_app.ui.components.UserAvatar
import com.jetamp.syndicate_app.ui.components.chat.MessageActionBar
import com.jetamp.syndicate_app.ui.components.chat.MessageDeleteConfirmationDialog
import com.jetamp.syndicate_app.ui.components.chat.SyndicChatHeader
import com.jetamp.syndicate_app.ui.components.getFormattedDateHeader
import com.jetamp.syndicate_app.ui.theme.SyndicColors
import com.jetamp.syndicate_app.ui.viewmodel.ChatRoomViewModel
import com.jetamp.syndicate_app.ui.viewmodel.ChatRoomViewModelFactory
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

@Composable
fun ChatRoomScreen(
    api: SyndicApiClient,
    currentUser: UserProfile,
    circle: CircleItem,
    initialDraft: String? = null,
    initialShareFiles: List<String> = emptyList(),
    onShareConsumed: () -> Unit = {},
    onBack: () -> Unit
) {
    val context = LocalContext.current
    var showCamera2 by remember { mutableStateOf(false) }
    var cameraPreviewFile by remember { mutableStateOf<File?>(null) }
    val feedbackView = LocalView.current
    val scope = rememberCoroutineScope()
    val clipboardManager = LocalClipboardManager.current

    val viewModel: ChatRoomViewModel = viewModel(
        key = circle.id,
        factory = ChatRoomViewModelFactory(api, currentUser, circle, initialDraft)
    )
    val uiState by viewModel.uiState.collectAsState()
    val playedBubbleIds = remember(circle.id) { mutableSetOf<String>() }
    val pendingOutgoingSoundCounts = remember(circle.id) { mutableMapOf<String, Int>() }
    var bubbleSoundBaselineReady by remember(circle.id) { mutableStateOf(false) }
    LaunchedEffect(uiState.messages, uiState.initialMessagesLoaded) {
        if (!bubbleSoundBaselineReady) {
            if (!uiState.initialMessagesLoaded) return@LaunchedEffect
            playedBubbleIds.addAll(uiState.messages.map { it.id })
            bubbleSoundBaselineReady = true
            return@LaunchedEffect
        }

        uiState.messages.forEach { message ->
            if (!playedBubbleIds.add(message.id)) return@forEach
            val fingerprint = when (message.kind) {
                "media" -> "${message.senderId}|media|${message.fileName ?: message.body}"
                "voice" -> "${message.senderId}|voice|${message.body}"
                else -> "${message.senderId}|${message.kind}|${message.body}"
            }
            if (message.senderId == currentUser.id) {
                if (message.id.startsWith("opt_")) {
                    pendingOutgoingSoundCounts[fingerprint] = (pendingOutgoingSoundCounts[fingerprint] ?: 0) + 1
                    SyndicChatSounds.playOutgoing(context)
                } else {
                    val pending = pendingOutgoingSoundCounts[fingerprint] ?: 0
                    if (pending > 0) pendingOutgoingSoundCounts[fingerprint] = pending - 1
                    else SyndicChatSounds.playOutgoing(context)
                }
            } else {
                SyndicChatSounds.playIncoming(context)
            }
        }
    }
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = uiState.messages.lastIndex.coerceAtLeast(0)
    )
    val headerScrollTarget by remember(listState) {
        derivedStateOf {
            if (listState.isScrollInProgress) 1f else 0f
        }
    }
    val headerScrollProgress by androidx.compose.animation.core.animateFloatAsState(
        targetValue = headerScrollTarget,
        animationSpec = androidx.compose.animation.core.tween(durationMillis = 520),
        label = "chat_header_scroll_glass"
    )
    val hazeState = rememberHazeState()
    val headerHazeStyle = remember(headerScrollProgress) {
        HazeStyle(
            backgroundColor = Color(0xCC081321),
            tint = null,
            blurRadius = (7f + headerScrollProgress * 15f).dp,
            noiseFactor = 0.025f
        )
    }
    var initialMessageLoadFinished by remember(circle.id) { mutableStateOf(false) }
    var initialPositionApplied by remember(circle.id) { mutableStateOf(false) }
    var previousMessageCount by remember(circle.id) { mutableIntStateOf(uiState.messages.size) }
    var previousLastMessageId by remember(circle.id) { mutableStateOf(uiState.messages.lastOrNull()?.id) }
    val inputFocusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current
    val density = LocalDensity.current
    val configuration = LocalConfiguration.current
    val imeBottomPx = WindowInsets.ime.getBottom(density)
    val anticipatedImeHeightPx = with(density) {
        (configuration.screenHeightDp.dp.toPx() * 0.48f).roundToInt()
    }
    var pendingKeyboardOpen by remember(circle.id) { mutableStateOf(false) }
    var keyboardWasVisible by remember(circle.id) { mutableStateOf(false) }
    var chatCoordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var inputBounds by remember { mutableStateOf<Rect?>(null) }
    var messageListBounds by remember { mutableStateOf<Rect?>(null) }
    val bubbleBounds = remember { mutableStateMapOf<String, Rect>() }
    var messageListHeight by remember { mutableIntStateOf(0) }
    var actionTarget by remember { mutableStateOf<MessageItem?>(null) }
    var replyThreadRootId by remember { mutableStateOf<String?>(null) }

    suspend fun scrollLatestMessageAboveInput(lastIndex: Int, extraBottomPx: Int = 0) {
        if (lastIndex < 0) return
        if (com.jetamp.syndicate_app.BuildConfig.DEBUG) {
            android.util.Log.d(
                "SyndicScroll",
                "place begin index=$lastIndex count=${uiState.messages.size} first=${listState.firstVisibleItemIndex}:${listState.firstVisibleItemScrollOffset}"
            )
        }
        var item = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == lastIndex }
        if (item == null) {
            // New tail is not composed when the reader is far up the history.
            // Bring it into layout once, then place it against the composer.
            listState.scrollToItem(lastIndex)
            androidx.compose.runtime.withFrameNanos { }
            item = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == lastIndex } ?: return
        }
        val listTop = messageListBounds?.top ?: return
        val composerTop = inputBounds?.top ?: return
        // LazyList scrollOffset is relative to viewportStartOffset. Subtract
        // that negative header-padding origin to convert our root coordinate.
        val safeBottomFromListTop = composerTop - listTop - extraBottomPx - with(density) { 10.dp.toPx() }
        if (safeBottomFromListTop <= 0f) return

        // One immediate placement avoids competing scroll animations when a
        // full list receives an optimistic row and then its canonical version.
        // The lower content padding gives LazyColumn room to clear the overlay.
        val targetOffset =
            (item.size - safeBottomFromListTop).roundToInt() - listState.layoutInfo.viewportStartOffset
        if (com.jetamp.syndicate_app.BuildConfig.DEBUG) {
            android.util.Log.d(
                "SyndicScroll",
                "place target index=$lastIndex itemSize=${item.size} viewportStart=${listState.layoutInfo.viewportStartOffset} listHeight=$messageListHeight listTop=$listTop composerTop=$composerTop reserve=$extraBottomPx safeBottom=$safeBottomFromListTop offset=$targetOffset"
            )
        }
        listState.scrollToItem(lastIndex, scrollOffset = targetOffset)
        androidx.compose.runtime.withFrameNanos { }
        androidx.compose.runtime.withFrameNanos { }
        val lastId = uiState.messages.getOrNull(lastIndex)?.id ?: return
        val actualBubbleBottom = bubbleBounds[lastId]?.bottom ?: return
        val actualComposerTop = inputBounds?.top ?: return
        val correction = actualBubbleBottom - actualComposerTop + with(density) { 10.dp.toPx() }
        if (com.jetamp.syndicate_app.BuildConfig.DEBUG) {
            android.util.Log.d(
                "SyndicScroll",
                "place verify index=$lastIndex bubbleBottom=$actualBubbleBottom composerTop=$actualComposerTop correction=$correction first=${listState.firstVisibleItemIndex}:${listState.firstVisibleItemScrollOffset}"
            )
        }
        if (correction > 1f) listState.scrollBy(correction)
    }

    fun replyTo(message: MessageItem) {
        scope.launch {
            viewModel.setReplyingTo(message)
            val targetIndex = uiState.messages.indexOfFirst { it.id == message.id }
            if (targetIndex >= 0) {
                // 1. ANCOR & SCROLL SELESAI DULU: Pesan digeser sampai tepat di tengah SEBELUM keyboard naik
                val centerOffset = (messageListHeight / 2).coerceAtLeast(0)
                listState.animateScrollToItem(
                    index = targetIndex,
                    scrollOffset = -centerOffset
                )
            }
            // 2. BARU SETELAH PESAN DI TENGAH, KEYBOARD DIMINTA NAIK
            delay(40)
            inputFocusRequester.requestFocus()
            keyboardController?.show()
        }
    }

    suspend fun prepareInputFocusAndScroll() {
        if (com.jetamp.syndicate_app.BuildConfig.DEBUG) {
            android.util.Log.d("SyndicScroll", "prepare focus ime=$imeBottomPx anticipated=$anticipatedImeHeightPx pending=$pendingKeyboardOpen")
        }
        if (uiState.messages.isNotEmpty()) {
            val reserveIme = if (imeBottomPx == 0) anticipatedImeHeightPx else 0
            pendingKeyboardOpen = reserveIme > 0
            androidx.compose.runtime.withFrameNanos { }
            scrollLatestMessageAboveInput(uiState.messages.lastIndex, extraBottomPx = reserveIme)
        }
    }

    LaunchedEffect(circle.id) {
        viewModel.loadMessages()
    }

    LaunchedEffect(uiState.initialMessagesLoaded, uiState.messages.size) {
        if (!uiState.initialMessagesLoaded || initialPositionApplied) return@LaunchedEffect
        // The first state emission can arrive before the lazy list and the
        // floating composer have reported root coordinates. Don't mark the
        // initial scroll complete until both anchors can be measured.
        while (messageListBounds == null || inputBounds == null || listState.layoutInfo.viewportSize.height <= 0) {
            androidx.compose.runtime.withFrameNanos { }
        }
        val lastIndex = uiState.messages.lastIndex
        if (lastIndex >= 0) {
            scrollLatestMessageAboveInput(lastIndex)
        }
        previousMessageCount = uiState.messages.size
        previousLastMessageId = uiState.messages.lastOrNull()?.id
        initialPositionApplied = true
        initialMessageLoadFinished = true
    }

    // The first input tap scrolls the tail into the predicted keyboard-safe
    // area before asking Android to show the IME. Once its final inset settles,
    // reconcile against the real composer position exactly once.
    LaunchedEffect(imeBottomPx > 0) {
        if (imeBottomPx <= 0) {
            pendingKeyboardOpen = false
            if (keyboardWasVisible) {
                keyboardWasVisible = false
                delay(120)
                androidx.compose.runtime.withFrameNanos { }
                if (initialPositionApplied && uiState.replyingTo == null && actionTarget == null && replyThreadRootId == null) {
                    uiState.messages.lastIndex.takeIf { it >= 0 }?.let { scrollLatestMessageAboveInput(it) }
                }
            }
            return@LaunchedEffect
        }
        keyboardWasVisible = true
        if (!pendingKeyboardOpen || !initialPositionApplied || uiState.replyingTo != null) return@LaunchedEffect
        delay(260)
        pendingKeyboardOpen = false
        androidx.compose.runtime.withFrameNanos { }
        val lastIndex = uiState.messages.lastIndex
        val lastVisibleIndex = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: return@LaunchedEffect
        if (lastIndex >= 0 && lastVisibleIndex >= lastIndex - 2 && actionTarget == null && replyThreadRootId == null) {
            scrollLatestMessageAboveInput(lastIndex)
        }
    }

    LaunchedEffect(uiState.messages.size, uiState.messages.lastOrNull()?.id, actionTarget?.id, replyThreadRootId) {
        val lastMessage = uiState.messages.lastOrNull()
        val tailChangedToOwnMessage =
            lastMessage != null && lastMessage.id != previousLastMessageId && lastMessage.senderId == currentUser.id
        val tailChanged = lastMessage != null && lastMessage.id != previousLastMessageId
        val optimisticIdReplacedByCanonical =
            uiState.messages.size == previousMessageCount &&
                previousLastMessageId?.startsWith("opt_") == true &&
                lastMessage?.id?.startsWith("opt_") == false &&
                lastMessage?.senderId == currentUser.id
        if (com.jetamp.syndicate_app.BuildConfig.DEBUG) {
            android.util.Log.d(
                "SyndicScroll",
                "effect count=${uiState.messages.size} previousCount=$previousMessageCount last=${lastMessage?.id} previousLast=$previousLastMessageId tailChanged=$tailChanged ownTailChanged=$tailChangedToOwnMessage optimisticReplaced=$optimisticIdReplacedByCanonical initialized=$initialPositionApplied keyboardBottom=$imeBottomPx"
            )
        }
        if (!initialPositionApplied) {
            previousMessageCount = uiState.messages.size
            previousLastMessageId = lastMessage?.id
            return@LaunchedEffect
        }
        if (
            actionTarget == null && replyThreadRootId == null &&
            initialMessageLoadFinished &&
            (tailChanged && !optimisticIdReplacedByCanonical)
        ) {
            val lastIndex = uiState.messages.lastIndex
            if (lastIndex >= 0) {
                val visibleItems = listState.layoutInfo.visibleItemsInfo
                val isAtBottom = visibleItems.isEmpty() || visibleItems.last().index >= previousMessageCount - 3

                // A new message only follows the tail when the reader was
                // already there. A sent-message ack or sync insertion must not
                // pull someone back down after they scrolled up to read history.
                if (isAtBottom || tailChangedToOwnMessage) {
                    scrollLatestMessageAboveInput(lastIndex)
                }
            }
        }
        previousMessageCount = uiState.messages.size
        previousLastMessageId = lastMessage?.id
    }

    LaunchedEffect(initialShareFiles) {
        if (initialShareFiles.isNotEmpty()) {
            val sharedUris = initialShareFiles.map { Uri.fromFile(File(it)) }
            if (sharedUris.size == 1) viewModel.sendAttachment(sharedUris.single())
            else viewModel.sendMultiplePhotos(sharedUris)
            onShareConsumed()
        }
    }

    var infoTarget by remember { mutableStateOf<MessageItem?>(null) }
    var pendingMessageDelete by remember { mutableStateOf<Pair<MessageItem, Boolean>?>(null) }
    val focusedMessageId = actionTarget?.id ?: uiState.replyingTo?.id
    val reactions = remember { mutableStateMapOf<String, String>() }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetMultipleContents()
    ) { uris: List<Uri> ->
        when (uris.size) {
            0 -> Unit
            1 -> viewModel.sendAttachment(uris.single())
            else -> viewModel.sendMultiplePhotos(uris)
        }
    }

    val documentPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) viewModel.sendAttachment(uri)
    }

    val audioPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) viewModel.sendAttachment(uri)
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) showCamera2 = true
    }

    val recordPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted && !viewModel.warnIfMicInUse()) {
            viewModel.startVoiceRecording()
        }
    }

    DisposableEffect(circle.id) {
        viewModel.setRoomVisible(true)
        onDispose { viewModel.setRoomVisible(false) }
    }

    LaunchedEffect(uiState.pingFlash) {
        if (uiState.pingFlash) {
            triggerPingVibration(context)
            viewModel.resetPingFlash()
        }
    }

    var swipeDragAmount by remember { mutableFloatStateOf(0f) }
    val isActionMode = actionTarget != null
    val isReplyMode = uiState.replyingTo != null
    val isFocusedState = isActionMode || isReplyMode
    val replyIndexesByMessage = remember(uiState.messages) {
        buildMap<String, List<Int>> {
            val grouped = mutableMapOf<String, MutableList<Int>>()
            uiState.messages.forEachIndexed { index, child ->
                if (child.body.startsWith("[Balas ke:")) {
                    val parentId = child.body.substringAfter("[Balas ke:").substringBefore("]").substringBefore("|").trim()
                    if (parentId.isNotEmpty()) grouped.getOrPut(parentId) { mutableListOf() }.add(index)
                }
            }
            grouped.forEach { (parentId, indices) -> put(parentId, indices) }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        // Latar belakang dengan blur lembut HANYA saat focused state aktif (Bubble terselect & Chat bar tetap 100% tajam di luar Box ini)
        SyndicLuxuryChatBackground(
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (isFocusedState) {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            Modifier.blur(8.dp, BlurredEdgeTreatment.Rectangle)
                        } else {
                            Modifier.alpha(0.7f)
                        }
                    } else {
                        Modifier
                    }
                )
        ) {}

        Box(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .navigationBarsPadding()
                    .hazeSource(hazeState)
                    .onGloballyPositioned { chatCoordinates = it }
                    .pointerInput(Unit) {
                        detectHorizontalDragGestures(
                            onDragEnd = {
                                if (swipeDragAmount > 60f) onBack()
                                swipeDragAmount = 0f
                            },
                            onHorizontalDrag = { _, dragAmount ->
                                swipeDragAmount += dragAmount
                            }
                        )
                    }
            ) {
                // Daftar pesan (LazyColumn)
                Box(modifier = Modifier.fillMaxSize()) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxSize()
                            .onSizeChanged { messageListHeight = it.height }
                            .onGloballyPositioned { messageListBounds = it.boundsInRoot() },
                        contentPadding = PaddingValues(
                            start = 12.dp,
                            top = if (uiState.statusNote == null) 110.dp else 148.dp,
                            end = 12.dp,
                            // Keep the last message clear of the floating composer
                            // and the keyboard while the list itself stays full-size.
                            bottom = with(density) {
                                (inputBounds?.height ?: 0f).toDp() +
                                    maxOf(
                                        WindowInsets.ime.getBottom(this),
                                        if (pendingKeyboardOpen) anticipatedImeHeightPx else 0
                                    ).toDp() + 24.dp
                            }
                        ),
                        verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.Bottom)
                    ) {
                        itemsIndexed(items = uiState.messages, key = { _, msg -> msg.id }) { index, msg ->
                            DisposableEffect(msg.id) { onDispose { bubbleBounds.remove(msg.id) } }
                            val prevMsg = uiState.messages.getOrNull(index - 1)
                            val curHeader = getFormattedDateHeader(msg.insertedAt)
                            val prevHeader = prevMsg?.let { getFormattedDateHeader(it.insertedAt) }
                            if (index == 0 || curHeader != prevHeader) {
                                DateHeaderItem(dateString = curHeader)
                            }
                            val isMine = msg.senderId == currentUser.id
                            val isThisActionActive = actionTarget?.id == msg.id
                            val shouldBlurBubble =
                                (actionTarget != null || isReplyMode) &&
                                    !isThisActionActive && focusedMessageId != msg.id

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.Bottom
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    ModernMessageBubble(
                                        api = api,
                                        message = msg,
                                        isMine = isMine,
                                        currentUserId = currentUser.id,
                                        peerName = uiState.peerUser?.displayName,
                                        onReply = { replyTo(msg) },
                                        onLongPress = {
                                            feedbackView.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                                            actionTarget = msg
                                        },
                                        onMediaCached = { viewModel.refreshMessagesLocal() },
                                        onError = { viewModel.clearStatusNote() },
                                        onRetry = { m -> viewModel.retryMessage(m) },
                                        isActionActive = isThisActionActive,
                                        reaction = reactions[msg.id],
                                        onResendImage = { file -> viewModel.sendAnnotatedImage(file) },
                                        onQuotedClick = { rootId -> replyThreadRootId = rootId },
                                        isReplyFocused = focusedMessageId == msg.id && actionTarget == null,
                                        modifier = Modifier
                                            .onGloballyPositioned { coords ->
                                                bubbleBounds[msg.id] = coords.boundsInRoot()
                                            }
                                            .then(
                                                if (shouldBlurBubble) {
                                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                                        Modifier.blur(8.dp, BlurredEdgeTreatment.Rectangle)
                                                    } else {
                                                        Modifier.alpha(0.4f)
                                                    }
                                                } else {
                                                    Modifier
                                                }
                                            )
                                    )
                                    val replyIndices = replyIndexesByMessage[msg.id].orEmpty()
                                    val replyCount = replyIndices.size
                                    if (replyCount > 0) {
                                        Row(
                                            modifier = Modifier
                                                .padding(start = if (isMine) 0.dp else 14.dp, top = 1.dp, bottom = 3.dp)
                                                .clip(CircleShape)
                                                .clickable {
                                                    replyThreadRootId = msg.id
                                                }
                                                .padding(horizontal = 8.dp, vertical = 3.dp),
                                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Box(Modifier.width(3.dp).height(17.dp).clip(CircleShape).background(Color(0xFF8CBDF2)))
                                            Text(
                                                text = "$replyCount ${if (replyCount == 1) "Reply" else "Replies"}  ›",
                                                color = Color.White,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    uiState.statusNote?.let { note ->
                        Text(
                            text = note,
                            color = Color.White,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(top = 104.dp)
                                .fillMaxWidth()
                                .background(Color(0x66202C40))
                                .padding(horizontal = 14.dp, vertical = 6.dp)
                                .zIndex(1f)
                        )
                    }

                    // (Scrim dihapus)
                }

                // Floating composer overlays the message viewport. The list's
                // dynamic bottom padding above reserves its visible area.
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .imePadding()
                        .zIndex(3f)
                ) {
                AnimatedVisibility(
                    visible = uiState.isPeerTyping,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically()
                ) {
                    com.jetamp.syndicate_app.ui.components.TypingIndicatorBubble(
                        name = uiState.peerUser?.displayName ?: "Lawan chat"
                    )
                }

                // Chat Bar / Input Bar (100% DI LUAR BLUR — SELALU TAJAM & RESPONSIF)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .onGloballyPositioned { inputBounds = it.boundsInRoot() }
                ) {
                    ModernChatInputBar(
                        input = uiState.input,
                        uploading = uiState.uploading,
                        replyingTo = uiState.replyingTo,
                        recording = uiState.isRecording,
                        recordElapsedMs = uiState.recordElapsedMs,
                        recordWaveform = uiState.recordWaveform,
                        onInputChange = { viewModel.onInputChange(it) },
                        onSend = { text -> viewModel.sendMessage(text) },
                        onCancelReply = { viewModel.setReplyingTo(null) },
                        onPickPhoto = { photoPicker.launch("image/*") },
                        onPickDocument = { documentPicker.launch(arrayOf("*/*")) },
                        onPickAudio = { audioPicker.launch("audio/*") },
                        onOpenCamera = {
                            val perm = android.Manifest.permission.CAMERA
                            if (ContextCompat.checkSelfPermission(context, perm) == PackageManager.PERMISSION_GRANTED) {
                                showCamera2 = true
                            } else {
                                permissionLauncher.launch(perm)
                            }
                        },
                        onMicClick = {
                            val perm = android.Manifest.permission.RECORD_AUDIO
                            val micBusy = viewModel.warnIfMicInUse()
                            val granted = ContextCompat.checkSelfPermission(context, perm) == PackageManager.PERMISSION_GRANTED
                            if (!micBusy && granted) {
                                viewModel.startVoiceRecording()
                            } else if (!micBusy) {
                                recordPermissionLauncher.launch(perm)
                            }
                        },
                        onCancelRecord = { viewModel.cancelVoiceRecording() },
                        onSendRecord = { viewModel.sendVoiceRecording() },
                        focusRequester = inputFocusRequester,
                        keyboardVisible = imeBottomPx > 0,
                        onFocus = { prepareInputFocusAndScroll() }
                    )
                }
                }
            }

            // Header overlays the scroll surface and remains crisp. The translucent
            // tint increases with scroll so the messages moving beneath it stay legible.
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .zIndex(2f)
                    .hazeEffect(state = hazeState, style = headerHazeStyle)
            ) {
                SyndicChatHeader(
                    api = api,
                    circle = circle,
                    peerUser = uiState.peerUser,
                    isPeerTyping = uiState.isPeerTyping,
                    onBack = onBack,
                    onSendPing = {
                        viewModel.sendPing(onPingSent = { triggerPingVibration(context) })
                    },
                    modifier = Modifier.graphicsLayer { alpha = 1f - headerScrollProgress * 0.08f }
                )
            }

            // ── Overlay action bar ────────────────────────────────────────────
            actionTarget?.let { target ->
                ActionBarOverlay(
                    bubble = bubbleBounds[target.id],
                    isMine = target.senderId == currentUser.id,
                    onDismiss = {
                        actionTarget = null
                        viewModel.setReplyingTo(null)
                    }
                ) {
                    MessageActionBar(
                        isMine = target.senderId == currentUser.id,
                        onReact = { emoji ->
                            reactions[target.id] = emoji
                            actionTarget = null
                        },
                        onReply = {
                            replyTo(target)
                            actionTarget = null
                        },
                        onCopy = {
                            val txt = when (target.kind) {
                                "media" -> target.fileName?.takeIf { it.isNotBlank() } ?: target.body
                                "voice" -> target.body.ifBlank { "[Pesan Suara]" }
                                "ping" -> "PING!!!"
                                else -> if (target.body.startsWith("[Balas ke:")) target.body.substringAfterLast("]\n") else target.body
                            }
                            clipboardManager.setText(AnnotatedString(txt))
                            actionTarget = null
                        },
                        onDeleteForMe = {
                            pendingMessageDelete = target to false
                            actionTarget = null
                        },
                        onDeleteForEveryone = {
                            pendingMessageDelete = target to true
                            actionTarget = null
                        }
                    )
                }
            }

            pendingMessageDelete?.let { (_, forEveryone) ->
                MessageDeleteConfirmationDialog(
                    forEveryone = forEveryone,
                    onDismiss = { pendingMessageDelete = null },
                    onConfirm = {
                        pendingMessageDelete?.let { (message, deleteForEveryone) ->
                            viewModel.deleteMessage(message.id, deleteForEveryone)
                        }
                        pendingMessageDelete = null
                    }
                )
            }

            infoTarget?.let { target ->
                MessageInfoDialog(message = target, onDismiss = { infoTarget = null })
            }

            replyThreadRootId?.let { rootId ->
                ReplyThreadDialog(
                    api = api,
                    root = uiState.messages.firstOrNull { it.id == rootId },
                    messages = uiState.messages,
                    currentUserId = currentUser.id,
                    peerName = uiState.peerUser?.displayName,
                    onDismiss = { replyThreadRootId = null },
                    onReply = { message ->
                        replyThreadRootId = null
                        replyTo(message)
                    },
                    onLongPress = { message ->
                        replyThreadRootId = null
                        actionTarget = message
                    },
                    onMediaCached = { viewModel.refreshMessagesLocal() },
                    onError = { viewModel.clearStatusNote() },
                    onRetry = { message -> viewModel.retryMessage(message) },
                    onResendImage = { file -> viewModel.sendAnnotatedImage(file) },
                    onQuotedClick = { nestedRootId -> replyThreadRootId = nestedRootId }
                )
            }

            if (showCamera2) {
                Camera2CaptureDialog(
                    onDismiss = { showCamera2 = false },
                    onCaptured = { file ->
                        cameraPreviewFile = file
                        showCamera2 = false
                    }
                )
            }
            cameraPreviewFile?.let { file ->
                CapturedCameraPreviewDialog(
                    file = file,
                    onRetake = {
                        file.delete()
                        cameraPreviewFile = null
                        showCamera2 = true
                    },
                    onSend = {
                        viewModel.sendAttachment(Uri.fromFile(file))
                        cameraPreviewFile = null
                    }
                )
            }
        }
    }
}

@Composable
private fun CapturedCameraPreviewDialog(
    file: File,
    onRetake: () -> Unit,
    onSend: () -> Unit
) {
    var preview by remember(file.absolutePath) { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
    LaunchedEffect(file.absolutePath) {
        preview = withContext(Dispatchers.IO) {
            runCatching {
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)).asImageBitmap()
            }.getOrNull()
        }
    }
    Dialog(
        onDismissRequest = onRetake,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Column(
            modifier = Modifier.fillMaxSize().background(Color.Black).padding(18.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                val image = preview
                if (image != null) {
                    Image(
                        bitmap = image,
                        contentDescription = "Pratinjau foto kamera",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Text("Menyiapkan pratinjau…", color = Color.White)
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier.weight(1f).height(54.dp).clip(CircleShape)
                        .background(Color(0xFF18283D)).clickable(onClick = onRetake),
                    contentAlignment = Alignment.Center
                ) { Text("Ambil ulang", color = Color.White, fontWeight = FontWeight.SemiBold) }
                Box(
                    modifier = Modifier.weight(1f).height(54.dp).clip(CircleShape)
                        .background(Color(0xFF087FE5)).clickable(onClick = onSend),
                    contentAlignment = Alignment.Center
                ) { Text("Kirim foto", color = Color.White, fontWeight = FontWeight.SemiBold) }
            }
        }
    }
}

private fun triggerPingVibration(context: Context) {
    runCatching {
        com.jetamp.syndicate_app.util.Android12Utils.triggerHapticFeedback(context)
    }
}

@Composable
private fun ActionBarOverlay(
    bubble: Rect?,
    isMine: Boolean,
    onDismiss: () -> Unit,
    content: @Composable () -> Unit
) {
    var origin by remember { mutableStateOf(Offset.Zero) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .zIndex(10f)
            .navigationBarsPadding()
            .imePadding()
            .onGloballyPositioned { origin = it.positionInRoot() }
    ) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss
                )
        )

        Layout(
            content = { Box { content() } },
            modifier = Modifier.matchParentSize()
        ) { measurables, constraints ->
            val bar = measurables.first().measure(constraints.copy(minWidth = 0, minHeight = 0))
            val width = constraints.maxWidth
            val height = constraints.maxHeight
            val gap = 12

            val maxX = (width - bar.width - gap).coerceAtLeast(0)
            val maxY = (height - bar.height).coerceAtLeast(0)

            var x = (width - bar.width) / 2
            var y = (height - bar.height) / 2
            if (bubble != null) {
                val top = (bubble.top - origin.y).toInt()
                val bottom = (bubble.bottom - origin.y).toInt()
                x = if (isMine) (bubble.right - origin.x).toInt() - bar.width
                else (bubble.left - origin.x).toInt()
                y = if (bottom + gap + bar.height <= height) bottom + gap
                else top - gap - bar.height
            }

            layout(width, height) {
                bar.place(x.coerceIn(0, maxX), y.coerceIn(0, maxY))
            }
        }
    }
}
