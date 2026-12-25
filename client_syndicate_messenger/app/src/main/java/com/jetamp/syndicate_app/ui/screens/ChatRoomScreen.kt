@file:OptIn(ExperimentalLayoutApi::class)

package com.jetamp.syndicate_app.ui.screens

import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jetamp.syndicate_app.data.CircleItem
import com.jetamp.syndicate_app.data.MessageItem
import com.jetamp.syndicate_app.data.SyndicApiClient
import com.jetamp.syndicate_app.data.UserProfile
import com.jetamp.syndicate_app.ui.components.DateHeaderItem
import com.jetamp.syndicate_app.ui.components.MessageActionBar
import com.jetamp.syndicate_app.ui.components.MessageInfoDialog
import com.jetamp.syndicate_app.ui.components.ModernChatHeader
import com.jetamp.syndicate_app.ui.components.ModernChatInputBar
import com.jetamp.syndicate_app.ui.components.ModernMessageBubble
import com.jetamp.syndicate_app.ui.components.SyndicLuxuryChatBackground
import com.jetamp.syndicate_app.ui.components.formatTimestamp
import com.jetamp.syndicate_app.ui.components.getFormattedDateHeader
import com.jetamp.syndicate_app.ui.theme.SyndicColors
import com.jetamp.syndicate_app.ui.theme.SyndicOutlinedButton
import com.jetamp.syndicate_app.ui.viewmodel.ChatRoomViewModel
import com.jetamp.syndicate_app.ui.viewmodel.ChatRoomViewModelFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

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
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    val viewModel: ChatRoomViewModel = viewModel(
        key = circle.id,
        factory = ChatRoomViewModelFactory(api, currentUser, circle, initialDraft)
    )
    val uiState by viewModel.uiState.collectAsState()

    // Muat ulang pesan dari server setiap ruang chat dibuka. Penting agar pesan
    // yang baru dikirim dari luar (mis. "Bagikan momen ke kontak") langsung tampil
    // tanpa harus menunggu polling 15 detik / reload manual.
    LaunchedEffect(circle.id) {
        viewModel.loadMessages()
    }

    // Kirim gambar yang dibagikan dari galeri (menu "Bagikan/Kirim ke") sekali
    // saat ruang chat tujuan dibuka.
    LaunchedEffect(initialShareFiles) {
        if (initialShareFiles.isNotEmpty()) {
            viewModel.sendMultiplePhotos(initialShareFiles.map { Uri.fromFile(File(it)) })
            onShareConsumed()
        }
    }

    // Target bubble yang sedang memunculkan menu aksi (long-press),
    // dan target dialog Informasi Pesan.
    var actionTarget by remember { mutableStateOf<MessageItem?>(null) }
    var infoTarget by remember { mutableStateOf<MessageItem?>(null) }
    val focusedMessageId = actionTarget?.id ?: uiState.replyingTo?.id
    // Reaksi cepat (sesi lokal): messageId -> emoji yang dipilih.
    val reactions = remember { mutableStateMapOf<String, String>() }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetMultipleContents()
    ) { uris: List<Uri> ->
        if (uris.isNotEmpty()) {
            viewModel.sendMultiplePhotos(uris)
        }
    }

    val documentPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.sendAttachment(uri)
        }
    }

    val audioPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.sendAttachment(uri)
        }
    }

    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicturePreview()
    ) { bitmap ->
        if (bitmap != null) {
            scope.launch {
                val cachedFile = withContext(Dispatchers.IO) {
                    val file = File(context.cacheDir, "cam_${System.currentTimeMillis()}.jpg")
                    file.outputStream().use { out ->
                        bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, out)
                    }
                    file
                }
                viewModel.sendAttachment(Uri.fromFile(cachedFile))
            }
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            runCatching {
                cameraLauncher.launch(null)
            }
        }
    }

    val recordPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            viewModel.startVoiceRecording()
        }
    }

    // Catatan: back (tombol sistem / gesture) ditangani oleh MainRoot lewat
    // PredictiveBackHandler + animasi geser ruang chat, sehingga tidak ada
    // BackHandler terpisah di sini yang bisa menutupi animasi predictive back.

    LaunchedEffect(uiState.pingFlash) {
        if (uiState.pingFlash) {
            triggerPingVibration(context)
            viewModel.resetPingFlash()
        }
    }

    val isImeVisible = WindowInsets.isImeVisible

    // Key hanya memakai boolean isImeVisible + jumlah pesan. Sebelumnya memakai nilai
    // padding IME (Float) yang berubah tiap frame saat animasi keyboard, sehingga
    // animateScrollToItem terus di-cancel dan animasi scroll jadi patah-patah.
    LaunchedEffect(isImeVisible, uiState.messages.size) {
        if (uiState.messages.isNotEmpty()) {
            delay(60)
            listState.animateScrollToItem(uiState.messages.size - 1)
        }
    }

    var swipeDragAmount by remember { mutableFloatStateOf(0f) }

    SyndicLuxuryChatBackground(
        modifier = Modifier.fillMaxSize()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectHorizontalDragGestures(
                        onDragEnd = {
                            if (swipeDragAmount > 60f) {
                                onBack()
                            }
                            swipeDragAmount = 0f
                        },
                        onHorizontalDrag = { _, dragAmount ->
                            swipeDragAmount += dragAmount
                        }
                    )
                }
                .navigationBarsPadding()
                .imePadding()
        ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .blur(
                    radius = if (focusedMessageId != null) 10.dp else 0.dp,
                    edgeTreatment = BlurredEdgeTreatment.Unbounded
                )
        ) {
            ModernChatHeader(
                api = api,
                circle = circle,
                peerUser = uiState.peerUser,
                isPeerTyping = uiState.isPeerTyping,
                onBack = onBack,
                onSendPing = {
                    viewModel.sendPing(onPingSent = { triggerPingVibration(context) })
                }
            )
        }

        if (uiState.statusNote != null) {
            Text(
                text = uiState.statusNote!!,
                color = SyndicColors.PureBlack,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(SyndicColors.SurfaceElevated)
                    .padding(horizontal = 14.dp, vertical = 6.dp)
                    .blur(
                        radius = if (focusedMessageId != null) 10.dp else 0.dp,
                        edgeTreatment = BlurredEdgeTreatment.Unbounded
                    )
            )
        }

        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
            contentPadding = PaddingValues(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            itemsIndexed(
                items = uiState.messages,
                key = { _, msg -> msg.id }
            ) { index, msg ->
                val prevMsg = uiState.messages.getOrNull(index - 1)
                val currentDateHeader = getFormattedDateHeader(msg.insertedAt)
                val prevDateHeader = prevMsg?.let { getFormattedDateHeader(it.insertedAt) }

                if (index == 0 || currentDateHeader != prevDateHeader) {
                    Box(
                        modifier = Modifier.blur(
                            radius = if (focusedMessageId != null) 10.dp else 0.dp,
                            edgeTreatment = BlurredEdgeTreatment.Unbounded
                        )
                    ) {
                        DateHeaderItem(dateString = currentDateHeader)
                    }
                }

                ModernMessageBubble(
                    api = api,
                    message = msg,
                    isMine = msg.senderId == currentUser.id,
                    currentUserId = currentUser.id,
                    peerName = uiState.peerUser?.displayName,
                    onReply = { viewModel.setReplyingTo(msg) },
                    onLongPress = { actionTarget = msg },
                    onMediaCached = { viewModel.refreshMessagesLocal() },
                    onError = { viewModel.clearStatusNote() },
                    onRetry = { m -> viewModel.retryMessage(m) },
                    isActionActive = actionTarget?.id == msg.id,
                    reaction = reactions[msg.id],
                    onResendImage = { file -> viewModel.sendAnnotatedImage(file) },
                    isReplyFocused = focusedMessageId == msg.id,
                    modifier = Modifier.blur(
                        radius = if (focusedMessageId != null && focusedMessageId != msg.id) 10.dp else 0.dp,
                        edgeTreatment = BlurredEdgeTreatment.Unbounded
                    )
                )
            }
        }

        AnimatedVisibility(
            visible = uiState.isPeerTyping,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically()
        ) {
            com.jetamp.syndicate_app.ui.components.TypingIndicatorBubble(name = uiState.peerUser?.displayName ?: "Lawan chat")
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .blur(
                    radius = if (focusedMessageId != null) 10.dp else 0.dp,
                    edgeTreatment = BlurredEdgeTreatment.Unbounded
                )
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
                        runCatching {
                            cameraLauncher.launch(null)
                        }
                    } else {
                        permissionLauncher.launch(perm)
                    }
                },
                onMicClick = {
                    val perm = android.Manifest.permission.RECORD_AUDIO
                    if (ContextCompat.checkSelfPermission(context, perm) == PackageManager.PERMISSION_GRANTED) {
                        viewModel.startVoiceRecording()
                    } else {
                        recordPermissionLauncher.launch(perm)
                    }
                },
                onCancelRecord = { viewModel.cancelVoiceRecording() },
                onSendRecord = { viewModel.sendVoiceRecording() }
            )
        }
      }

        // Menu aksi mengambang tepat di samping bubble yang dipilih (long-press):
        // melengkung ke kiri untuk pesan sendiri, condong ke kanan untuk pesan lawan.
        AnimatedVisibility(
            visible = actionTarget != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize()
        ) {
            val target = actionTarget
            if (target != null) {
                val isMine = target.senderId == currentUser.id
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { actionTarget = null }
                ) {
                    Box(
                        modifier = Modifier
                            .align(if (isMine) Alignment.CenterEnd else Alignment.CenterStart)
                            .padding(horizontal = 16.dp)
                    ) {
                        MessageActionBar(
                            isMine = isMine,
                            onReact = { emoji ->
                                reactions[target.id] = emoji
                                actionTarget = null
                            },
                            onInfo = {
                                infoTarget = target
                                actionTarget = null
                            },
                            onDeleteForMe = {
                                viewModel.deleteMessage(target.id, false)
                                actionTarget = null
                            },
                            onDeleteForEveryone = {
                                viewModel.deleteMessage(target.id, true)
                                actionTarget = null
                            },
                            onDismiss = { actionTarget = null }
                        )
                    }
                }
            }
        }

        infoTarget?.let { target ->
            MessageInfoDialog(message = target, onDismiss = { infoTarget = null })
        }
    }
}

private fun triggerPingVibration(context: Context) {
    com.jetamp.syndicate_app.util.Android12Utils.triggerHapticFeedback(context)
}
