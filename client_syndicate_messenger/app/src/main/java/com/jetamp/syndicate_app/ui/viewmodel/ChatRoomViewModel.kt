@file:OptIn(FlowPreview::class)

package com.jetamp.syndicate_app.ui.viewmodel

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.jetamp.syndicate_app.BuildConfig
import com.jetamp.syndicate_app.data.CircleItem
import com.jetamp.syndicate_app.data.ContactItem
import com.jetamp.syndicate_app.data.ContactUser
import com.jetamp.syndicate_app.data.MessageItem
import com.jetamp.syndicate_app.data.SyndicApiClient
import com.jetamp.syndicate_app.data.SyndicCrypt
import com.jetamp.syndicate_app.data.SyndicVoiceCrypto
import com.jetamp.syndicate_app.data.SyndicVoiceRecorder
import com.jetamp.syndicate_app.data.UserProfile
import com.jetamp.syndicate_app.data.ackMessage
import com.jetamp.syndicate_app.data.connectCircleWebSocket
import com.jetamp.syndicate_app.data.deleteMessage
import com.jetamp.syndicate_app.data.draftPeerId
import com.jetamp.syndicate_app.data.ensureDirectCircle
import com.jetamp.syndicate_app.data.formatVoiceDuration
import com.jetamp.syndicate_app.data.isDraftCircle
import com.jetamp.syndicate_app.data.listCircles
import com.jetamp.syndicate_app.data.listContacts
import com.jetamp.syndicate_app.data.listMessages
import com.jetamp.syndicate_app.data.presignVoiceUpload
import com.jetamp.syndicate_app.data.sendMediaMessage
import com.jetamp.syndicate_app.data.sendMessage
import com.jetamp.syndicate_app.data.sendPing
import com.jetamp.syndicate_app.data.sendVoiceMessage
import com.jetamp.syndicate_app.data.uploadEncryptedBlob
import com.jetamp.syndicate_app.data.uploadMedia
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.sample
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class ChatRoomUiState(
    val messages: List<MessageItem> = emptyList(),
    val input: String = "",
    val uploading: Boolean = false,
    val statusNote: String? = null,
    val showAddMember: Boolean = false,
    val acceptedContacts: List<ContactItem> = emptyList(),
    val peerUser: ContactUser? = null,
    val replyingTo: MessageItem? = null,
    val pingFlash: Boolean = false,
    val isLoading: Boolean = false,
    val isPeerTyping: Boolean = false,
    // Rekaman voice note
    val isRecording: Boolean = false,
    val recordElapsedMs: Long = 0L,
    val recordWaveform: List<Int> = emptyList()
)

class ChatRoomViewModel(
    private val api: SyndicApiClient,
    val currentUser: UserProfile,
    val circle: CircleItem,
    initialDraft: String? = null
) : ViewModel() {

    // Ruang "draft": circle belum benar-benar ada di server. Circle asli baru dibuat
    // saat pesan pertama dikirim, sehingga membuka kontak tanpa mengirim apa pun tidak
    // memunculkan chat kosong di daftar.
    private var isDraft: Boolean = circle.isDraftCircle()
    private var activeCircleId: String = circle.id
    private val circleId: String get() = activeCircleId

    private fun getLocalDecryptedMessages(circleId: String): List<MessageItem> {
        val raw = api.localStore.getMessages(circleId)
        return raw.map { msg ->
            if (msg.body.startsWith("[E2EE:v1]")) {
                msg.copy(body = SyndicCrypt.decryptE2EE(msg.body, circleId))
            } else {
                msg
            }
        }
    }

    private val _uiState = MutableStateFlow(ChatRoomUiState(
        messages = getLocalDecryptedMessages(circleId),
        input = initialDraft.orEmpty()
    ))
    val uiState: StateFlow<ChatRoomUiState> = _uiState.asStateFlow()

    private val cancelledOptIds = mutableSetOf<String>()
    private var wsManager: com.jetamp.syndicate_app.data.SyndicWebSocketManager? = null
    private var peerTypingJob: kotlinx.coroutines.Job? = null
    private var selfTypingJob: kotlinx.coroutines.Job? = null
    private var pollingJob: kotlinx.coroutines.Job? = null
    private var recorder: com.jetamp.syndicate_app.data.SyndicVoiceRecorder? = null
    private var recordTickerJob: kotlinx.coroutines.Job? = null

    // Debounced & Sampled Flow streams for high-performance network batching
    private val typingSignalFlow = MutableSharedFlow<Boolean>(
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    private val readAckFlow = MutableSharedFlow<String>(
        extraBufferCapacity = 64,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )

    init {
        resolvePeerUser()
        // Draft room belum punya circle di server: tunda polling & WebSocket sampai
        // circle benar-benar terbentuk (saat pesan pertama dikirim).
        if (!isDraft) {
            startPolling()
            startWebSocket()
        }
        setupDebouncedFlows()
    }

    /**
     * Pastikan circle sungguhan sudah ada sebelum mengirim pesan. Untuk ruang draft,
     * ini membuat circle direct ke server sekali lalu memulai polling + WebSocket.
     * Mengembalikan false (dan menampilkan catatan status) bila gagal.
     */
    private suspend fun ensureCircleReady(): Boolean {
        if (!isDraft) return true
        val peerId = circle.draftPeerId()
        if (peerId == null) {
            isDraft = false
            return true
        }
        return api.ensureDirectCircle(peerId).fold(
            onSuccess = { real ->
                activeCircleId = real.id
                isDraft = false
                startPolling()
                startWebSocket()
                true
            },
            onFailure = { err ->
                _uiState.update { it.copy(statusNote = friendlyNote(err) ?: "Gagal memulai chat.") }
                false
            }
        )
    }

    private fun setupDebouncedFlows() {
        viewModelScope.launch {
            typingSignalFlow
                .debounce(350)
                .collect { isTyping ->
                    wsManager?.sendTypingStatus(isTyping)
                }
        }

        viewModelScope.launch(Dispatchers.IO) {
            readAckFlow
                .sample(500)
                .collect { msgId ->
                    api.ackMessage(msgId, "read")
                }
        }
    }

    private fun startWebSocket() {
        wsManager?.disconnect()
        wsManager = api.connectCircleWebSocket(
            circleId = circleId,
            currentUserId = currentUser.id,
            onNewMessage = { viewModelScope.launch { loadMessages() } },
            onMessageDeleted = { messageId ->
                viewModelScope.launch {
                    withContext(Dispatchers.IO) {
                        api.localStore.hideMessage(messageId, circleId)
                    }
                    refreshMessagesLocal()
                }
            },
            onTypingStatusChanged = { userId, isTyping ->
                if (userId != currentUser.id) {
                    _uiState.update { it.copy(isPeerTyping = isTyping) }
                    if (isTyping) {
                        peerTypingJob?.cancel()
                        peerTypingJob = viewModelScope.launch {
                            delay(3500)
                            _uiState.update { it.copy(isPeerTyping = false) }
                        }
                    }
                }
            },
            onPresenceUpdated = { userId, presence ->
                // Perbarui status peer secara realtime; server sudah menyaring
                // berdasarkan setelan privacy sehingga nilai ini aman ditampilkan.
                if (userId != currentUser.id) {
                    _uiState.update { state ->
                        val peer = state.peerUser
                        if (peer != null && peer.id == userId) {
                            state.copy(peerUser = peer.copy(presence = presence))
                        } else {
                            state
                        }
                    }
                }
            }
        )
    }

    override fun onCleared() {
        super.onCleared()
        wsManager?.disconnect()
        peerTypingJob?.cancel()
        selfTypingJob?.cancel()
        pollingJob?.cancel()
        recordTickerJob?.cancel()
        recorder?.cancel()
        recorder = null
        com.jetamp.syndicate_app.data.SyndicVoicePlayer.stop()
    }

    private fun resolvePeerUser() {
        viewModelScope.launch {
            val peerFromCircle = circle.members.firstOrNull { it.id != currentUser.id && it.displayName.isNotBlank() }
            if (peerFromCircle != null) {
                _uiState.update { it.copy(peerUser = peerFromCircle) }
            }

            api.listContacts().onSuccess { contacts ->
                val accepted = contacts.filter { it.status == "accepted" }
                val matchedContact = accepted.firstOrNull { c ->
                    val peer = if (c.requester.id == currentUser.id) c.recipient else c.requester
                    peer.id != currentUser.id && (
                        circle.kind == "direct" && (
                            circle.name.equals(peer.displayName, ignoreCase = true) ||
                            circle.name.contains(peer.pin, ignoreCase = true)
                        )
                    )
                }
                val peer = matchedContact?.let { c ->
                    if (c.requester.id == currentUser.id) c.recipient else c.requester
                } ?: peerFromCircle ?: run {
                    val otherSenderId = _uiState.value.messages.firstOrNull { it.senderId != currentUser.id }?.senderId
                    if (otherSenderId != null) {
                        ContactUser(id = otherSenderId, pin = "", displayName = circle.name.takeIf { it != currentUser.displayName } ?: "Chat", presence = "offline")
                    } else {
                        null
                    }
                }

                val safePeer = if (peer?.id == currentUser.id) null else peer
                _uiState.update { it.copy(acceptedContacts = accepted, peerUser = safePeer) }
            }
        }
    }

    private fun startPolling() {
        pollingJob?.cancel()
        pollingJob = viewModelScope.launch {
            while (true) {
                delay(15000)
                loadMessages()
            }
        }
    }

    fun refreshMessagesLocal() {
        if (api.isCircleDeleted(circleId)) {
            _uiState.update { it.copy(messages = emptyList()) }
            return
        }
        val decrypted = getLocalDecryptedMessages(circleId)
        _uiState.update { it.copy(messages = decrypted) }
    }

    suspend fun loadMessages() {
        // Ruang draft belum punya circle di server -> belum ada yang bisa dimuat.
        if (isDraft) return
        if (api.isCircleDeleted(circleId)) {
            withContext(Dispatchers.IO) {
                synchronized(api.circleDataLock) {
                    api.localStore.deleteCircleLocal(circleId)
                }
            }
            _uiState.update { it.copy(messages = emptyList(), statusNote = null) }
            return
        }
        api.listMessages(circleId).onSuccess { list ->
            if (api.isCircleDeleted(circleId)) {
                _uiState.update { it.copy(messages = emptyList(), statusNote = null) }
                return@onSuccess
            }
            // Server terjangkau kembali -> catatan "time out" dibersihkan dan
            // pesan yang sebelumnya gagal dikirim dicoba ulang otomatis.
            autoRecoverFailedMessages()
            if (api.isCircleDeleted(circleId)) {
                _uiState.update { it.copy(messages = emptyList(), statusNote = null) }
                return@onSuccess
            }
            val decryptedList = list.map { msg ->
                if (msg.body.startsWith("[E2EE:v1]")) {
                    msg.copy(body = SyndicCrypt.decryptE2EE(msg.body, circleId))
                } else {
                    msg
                }
            }

            val prevLastPing = _uiState.value.messages.lastOrNull { it.kind == "ping" && it.senderId != currentUser.id }?.id
            val newLastPing = decryptedList.lastOrNull { it.kind == "ping" && it.senderId != currentUser.id }?.id
            val shouldFlash = newLastPing != null && newLastPing != prevLastPing && _uiState.value.messages.isNotEmpty()

            if (decryptedList != _uiState.value.messages || shouldFlash) {
                _uiState.update { it.copy(messages = decryptedList, pingFlash = shouldFlash) }
            }

            val unread = decryptedList.filter { it.senderId != currentUser.id && it.readAt == null }
            if (unread.isNotEmpty()) {
                // Tandai sudah dibaca secara lokal agar badge "belum dibaca" tetap akurat
                // meski laporan dibaca ke server dimatikan.
                withContext(Dispatchers.IO) {
                    api.localStore.markIncomingMessagesReadLocal(circleId, currentUser.id)
                }
                // Kirim laporan dibaca ke server hanya bila fitur read receipt diaktifkan.
                if (currentUser.readReceiptsEnabled) {
                    unread.forEach { msg -> readAckFlow.tryEmit(msg.id) }
                }
            }
        }.onFailure {
            if (api.isCircleDeleted(circleId)) {
                _uiState.update { it.copy(messages = emptyList(), statusNote = null) }
            }
        }
    }

    fun onInputChange(newInput: String) {
        _uiState.update { it.copy(input = newInput) }
        if (newInput.isNotBlank()) {
            typingSignalFlow.tryEmit(true)
            selfTypingJob?.cancel()
            selfTypingJob = viewModelScope.launch {
                delay(3000)
                typingSignalFlow.tryEmit(false)
            }
        } else {
            typingSignalFlow.tryEmit(false)
        }
    }

    fun setReplyingTo(message: MessageItem?) {
        _uiState.update { it.copy(replyingTo = message) }
    }

    private suspend fun resolveDirectPeerId(circleId: String): String? {
        if (circle.kind != "direct") return null

        circle.draftPeerId()?.let { return it }
        circle.members.firstOrNull { it.id != currentUser.id }?.let { return it.id }
        _uiState.value.peerUser?.id
            ?.takeIf { it != currentUser.id }
            ?.let { return it }
        api.directPeerIdFor(circleId, currentUser.id)?.let { return it }

        val contacts = _uiState.value.acceptedContacts.ifEmpty {
            api.listContacts().getOrElse { emptyList() }.filter { it.status == "accepted" }
        }
        return contacts.firstNotNullOfOrNull { contact ->
            val peer = if (contact.requester.id == currentUser.id) contact.recipient else contact.requester
            peer.id.takeIf {
                peer.id != currentUser.id &&
                    (circle.name.equals(peer.displayName, ignoreCase = true) ||
                        (peer.pin.isNotBlank() && circle.name.contains(peer.pin, ignoreCase = true)))
            }
        }
    }

    private suspend fun retryInRecoveredDirectCircle(
        peerId: String,
        failedCircleId: String,
        text: String,
        tempId: String,
        tempMessage: MessageItem
    ): Boolean {
        val recoveredCircle = api.ensureDirectCircle(peerId).getOrElse { return false }
        if (recoveredCircle.id == failedCircleId) return false

        pollingJob?.cancel()
        wsManager?.disconnect()
        activeCircleId = recoveredCircle.id
        isDraft = false
        startPolling()
        startWebSocket()

        val recoveredMessage = tempMessage.copy(circleId = recoveredCircle.id)
        withContext(Dispatchers.IO) {
            api.localStore.deleteMessageLocal(tempId)
            api.localStore.upsertMessages(listOf(recoveredMessage))
        }
        refreshMessagesLocal()

        return api.sendMessage(
            recoveredCircle.id,
            SyndicCrypt.encryptE2EE(text, recoveredCircle.id)
        ).fold(
            onSuccess = {
                withContext(Dispatchers.IO) {
                    api.localStore.deleteMessageLocal(tempId)
                }
                loadMessages()
                _uiState.update { it.copy(statusNote = null) }
                true
            },
            onFailure = {
                withContext(Dispatchers.IO) {
                    api.localStore.upsertMessages(
                        listOf(recoveredMessage.copy(deliveredAt = "failed"))
                    )
                }
                refreshMessagesLocal()
                _uiState.update {
                    it.copy(statusNote = "Pesan gagal dikirim. Silakan coba lagi.")
                }
                true
            }
        )
    }

    fun sendMessage(customText: String? = null) {
        val rawText = customText?.trim() ?: _uiState.value.input.trim()
        if (rawText.isBlank() || _uiState.value.uploading) return
        typingSignalFlow.tryEmit(false)

        val reply = _uiState.value.replyingTo
        val text = if (reply != null) {
            // Format kutipan: [Balas ke: senderId|kind|mediaUrl|mediaKey|preview]
            // senderId dipakai untuk menampilkan label "You" saat yang dibalas
            // adalah pesan sendiri; mediaUrl/mediaKey dipakai untuk pratinjau foto.
            val preview = when {
                reply.kind == "media" -> reply.fileName ?: reply.body
                reply.kind == "ping" -> "PING!!!"
                else -> reply.body
            }.replace("\n", " ").trim().take(80)
            "[Balas ke: ${reply.senderId}|${reply.kind}|${reply.mediaUrl.orEmpty()}|${reply.mediaKey.orEmpty()}|$preview]\n$rawText"
        } else {
            rawText
        }

        _uiState.update { it.copy(input = "", replyingTo = null) }
        viewModelScope.launch {
            // Untuk ruang draft, circle asli dibuat lebih dulu di sini. Bila gagal
            // (mis. jaringan), kembalikan teks & balasan agar tidak hilang.
            if (!ensureCircleReady()) {
                _uiState.update { it.copy(input = rawText, replyingTo = reply) }
                return@launch
            }
            val e2eePayload = SyndicCrypt.encryptE2EE(text, circleId)
            val tempId = "opt_text_${System.currentTimeMillis()}"
            val tempMessage = MessageItem(
                id = tempId,
                circleId = circleId,
                senderId = currentUser.id,
                kind = "text",
                body = text,
                mediaUrl = null,
                mediaKey = null,
                mimeType = null,
                fileName = null,
                sizeBytes = 0L,
                localPath = null,
                deliveredAt = null,
                readAt = null,
                insertedAt = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", java.util.Locale.US).format(java.util.Date())
            )

            withContext(Dispatchers.IO) {
                api.localStore.upsertMessages(listOf(tempMessage))
            }
            refreshMessagesLocal()

            api.sendMessage(circleId, e2eePayload)
                .onSuccess {
                    withContext(Dispatchers.IO) {
                        api.localStore.deleteMessageLocal(tempId)
                    }
                    loadMessages()
                }
                .onFailure { err ->
                    if (err.message?.contains("403") == true) {
                        val peerId = resolveDirectPeerId(circleId)
                        val recovered = peerId?.let {
                            retryInRecoveredDirectCircle(
                                peerId = it,
                                failedCircleId = circleId,
                                text = text,
                                tempId = tempId,
                                tempMessage = tempMessage
                            )
                        } ?: false
                        if (!recovered) {
                            withContext(Dispatchers.IO) {
                                api.localStore.deleteMessageLocal(tempId)
                            }
                            refreshMessagesLocal()
                            _uiState.update {
                                it.copy(
                                    input = rawText,
                                    replyingTo = reply,
                                    statusNote = "Pesan gagal dikirim. Silakan coba lagi."
                                )
                            }
                        }
                    } else {
                        withContext(Dispatchers.IO) {
                            val failedMsg = tempMessage.copy(deliveredAt = "failed")
                            api.localStore.upsertMessages(listOf(failedMsg))
                        }
                        refreshMessagesLocal()
                        _uiState.update { it.copy(statusNote = "time out") }
                    }
                }
        }
    }

    /**
     * Dipanggil saat server berhasil dijangkau kembali. Menghapus catatan "time out"
     * yang tersisa dan mengirim ulang pesan yang berstatus gagal agar tidak
     * menggantung selamanya setelah koneksi pulih.
     */
    private suspend fun autoRecoverFailedMessages() {
        val failed = withContext(Dispatchers.IO) {
            api.localStore.getMessages(circleId).filter { it.deliveredAt == "failed" }
        }
        if (failed.isNotEmpty()) {
            var anyRecovered = false
            failed.forEach { msg ->
                val payload = SyndicCrypt.encryptE2EE(msg.body, circleId)
                api.sendMessage(circleId, payload).onSuccess {
                    withContext(Dispatchers.IO) { api.localStore.deleteMessageLocal(msg.id) }
                    anyRecovered = true
                }
            }
            if (anyRecovered) refreshMessagesLocal()
        }
        if (_uiState.value.statusNote != null) {
            _uiState.update { it.copy(statusNote = null) }
        }
    }

    /**
     * Ubah error menjadi catatan status yang ramah. Kegagalan jaringan murni
     * (mis. "Unable to resolve host ...") hanya ditampilkan di build DEBUG untuk
     * kebutuhan diagnosis; di build RILIS disembunyikan karena status koneksi
     * sudah diwakili indikator merah/hijau di topbar. Error non-jaringan (mis.
     * respons HTTP dari server) tetap ditampilkan apa adanya di semua build.
     */
    private fun friendlyNote(err: Throwable): String? {
        val msg = err.message.orEmpty()
        val isNetwork = err is java.net.UnknownHostException ||
            err is java.net.ConnectException ||
            err is java.net.SocketTimeoutException ||
            msg.contains("Unable to resolve", ignoreCase = true) ||
            msg.contains("Failed to connect", ignoreCase = true) ||
            msg.contains("Unable to", ignoreCase = true) ||
            msg.contains("timeout", ignoreCase = true) ||
            msg.contains("timed out", ignoreCase = true)
        return when {
            isNetwork -> if (BuildConfig.DEBUG) msg.ifBlank { null } else null
            else -> msg.ifBlank { null }
        }
    }

    fun retryMessage(message: MessageItem) {
        viewModelScope.launch {
            val e2eePayload = SyndicCrypt.encryptE2EE(message.body, circleId)

            api.sendMessage(circleId, e2eePayload)
                .onSuccess {
                    withContext(Dispatchers.IO) {
                        api.localStore.deleteMessageLocal(message.id)
                    }
                    loadMessages()
                }
                .onFailure {
                    _uiState.update { it.copy(statusNote = "time out") }
                }
        }
    }

    fun sendPing(onPingSent: () -> Unit) {
        viewModelScope.launch {
            if (!ensureCircleReady()) return@launch
            onPingSent()
            api.sendPing(circleId)
                .onSuccess { loadMessages() }
                .onFailure { err -> _uiState.update { it.copy(statusNote = friendlyNote(err)) } }
        }
    }

    private fun compressImageForUpload(inputFile: File): File {
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(inputFile.absolutePath, bounds)
            val maxDim = maxOf(bounds.outWidth, bounds.outHeight)
            if (maxDim <= 1600) return inputFile
            var sampleSize = 1
            while (maxDim / sampleSize > 1600) {
                sampleSize *= 2
            }
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
            }
            val bitmap = BitmapFactory.decodeFile(inputFile.absolutePath, opts) ?: return inputFile
            val compressedFile = File(inputFile.parentFile, "compressed_${System.currentTimeMillis()}_${inputFile.name}")
            compressedFile.outputStream().use { out ->
                bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, out)
            }
            bitmap.recycle()
            compressedFile
        }.getOrDefault(inputFile)
    }

    // ------------------------------------------------------------------
    // Voice note: rekam, kirim (E2EE + presigned upload), batal
    // ------------------------------------------------------------------

    /** Mulai merekam voice note (izin RECORD_AUDIO harus diminta UI lebih dulu). */
    fun startVoiceRecording() {
        if (_uiState.value.isRecording) return
        val rec = SyndicVoiceRecorder(api.appContext)
        if (!runCatching { rec.start() }.getOrDefault(false)) {
            _uiState.update { it.copy(statusNote = "Tidak bisa merekam audio.") }
            return
        }
        recorder = rec
        _uiState.update { it.copy(isRecording = true, recordElapsedMs = 0L, recordWaveform = emptyList()) }

        recordTickerJob?.cancel()
        recordTickerJob = viewModelScope.launch {
            while (isActive) {
                val r = recorder ?: break
                val amp = r.liveAmplitude
                _uiState.update {
                    it.copy(
                        recordElapsedMs = r.elapsedMs().toLong(),
                        recordWaveform = (it.recordWaveform + amp).takeLast(40)
                    )
                }
                delay(80)
            }
        }
    }

    /** Batalkan rekaman tanpa mengirim. */
    fun cancelVoiceRecording() {
        recordTickerJob?.cancel()
        recorder?.cancel()
        recorder = null
        _uiState.update { it.copy(isRecording = false, recordElapsedMs = 0L, recordWaveform = emptyList()) }
    }

    /** Hentikan rekaman lalu enkripsi (AES-256-GCM) dan unggah via presigned URL. */
    fun sendVoiceRecording() {
        val rec = recorder ?: return
        recordTickerJob?.cancel()
        recorder = null
        val result = runCatching { rec.stop() }.getOrNull()
        _uiState.update { it.copy(isRecording = false, recordElapsedMs = 0L, recordWaveform = emptyList()) }

        if (result == null || result.durationMs < 500) {
            result?.file?.delete()
            _uiState.update { it.copy(statusNote = "Rekaman terlalu pendek.") }
            return
        }

        viewModelScope.launch {
            if (!ensureCircleReady()) {
                result.file.delete()
                return@launch
            }
            val tempId = "opt_voice_${System.currentTimeMillis()}"
            val label = "Pesan Suara (${formatVoiceDuration(result.durationMs)})"
            val tempMessage = MessageItem(
                id = tempId,
                circleId = circleId,
                senderId = currentUser.id,
                kind = "voice",
                body = label,
                mimeType = result.mimeType,
                sizeBytes = result.sizeBytes,
                localPath = result.file.absolutePath,
                insertedAt = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", java.util.Locale.US).format(java.util.Date()),
                durationMs = result.durationMs,
                waveform = result.waveform
            )

            withContext(Dispatchers.IO) {
                api.localStore.upsertMessages(listOf(tempMessage))
            }
            refreshMessagesLocal()

            runCatching {
                val plainBytes = withContext(Dispatchers.IO) { result.file.readBytes() }
                val encrypted = SyndicVoiceCrypto.encrypt(plainBytes)
                val slot = api.presignVoiceUpload(result.mimeType).getOrThrow()
                api.uploadEncryptedBlob(slot.uploadUrl, encrypted.bytes).getOrThrow()
                api.sendVoiceMessage(
                    circleId = circleId,
                    storageKey = slot.storageKey,
                    aesKeyBase64 = encrypted.keyBase64,
                    ivBase64 = encrypted.ivBase64,
                    durationMs = result.durationMs,
                    waveform = result.waveform,
                    sizeBytes = encrypted.bytes.size.toLong(),
                    mimeType = result.mimeType,
                    localPath = result.file.absolutePath
                ).getOrThrow()
            }.onSuccess {
                withContext(Dispatchers.IO) {
                    api.localStore.deleteMessageLocal(tempId)
                }
                loadMessages()
            }.onFailure { err ->
                _uiState.update { it.copy(statusNote = "Gagal kirim voice note: ${err.message}") }
            }
        }
    }

    fun sendAttachment(uri: Uri) {
        viewModelScope.launch {
            if (!ensureCircleReady()) return@launch
            val (cachedFile, resolvedName, mimeType) = withContext(Dispatchers.IO) {
                api.localStore.cacheFileFromUri(uri, "attachment")
            }

            val tempId = "opt_${System.currentTimeMillis()}"
            val tempMessage = MessageItem(
                id = tempId,
                circleId = circleId,
                senderId = currentUser.id,
                kind = "media",
                body = resolvedName,
                mediaUrl = null,
                mediaKey = null,
                mimeType = mimeType,
                fileName = resolvedName,
                sizeBytes = cachedFile.length(),
                localPath = cachedFile.absolutePath,
                deliveredAt = null,
                readAt = null,
                insertedAt = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", java.util.Locale.US).format(java.util.Date())
            )

            withContext(Dispatchers.IO) {
                api.localStore.upsertMessages(listOf(tempMessage))
            }
            refreshMessagesLocal()

            // Background upload
            runCatching {
                val fileToUpload = compressImageForUpload(cachedFile)
                val uploaded = api.uploadMedia(fileToUpload, resolvedName, mimeType).getOrThrow()
                if (tempId in cancelledOptIds) {
                    return@runCatching
                }
                api.sendMediaMessage(circleId, uploaded, cachedFile.absolutePath).getOrThrow()
            }.onSuccess {
                if (tempId !in cancelledOptIds) {
                    withContext(Dispatchers.IO) {
                        api.localStore.deleteMessageLocal(tempId)
                    }
                    loadMessages()
                }
            }.onFailure { err ->
                if (tempId !in cancelledOptIds) {
                    _uiState.update { it.copy(statusNote = "Upload gagal: ${err.message}") }
                }
            }
        }
    }

    fun sendMultiplePhotos(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            _uiState.update { it.copy(uploading = true) }
            if (!ensureCircleReady()) {
                _uiState.update { it.copy(uploading = false) }
                return@launch
            }
            val uploadedMediaList = mutableListOf<com.jetamp.syndicate_app.data.UploadedMedia>()
            val localPaths = mutableListOf<String>()
            val tempId = "opt_multi_${System.currentTimeMillis()}"
            var primaryLocalPath: String? = null

            withContext(Dispatchers.IO) {
                uris.forEachIndexed { idx, uri ->
                    val (cachedFile, _, _) = api.localStore.cacheFileFromUri(uri, "photo_$idx.jpg")
                    localPaths.add(cachedFile.absolutePath)
                    if (idx == 0) primaryLocalPath = cachedFile.absolutePath
                }
            }

            val tempMessage = MessageItem(
                id = tempId,
                circleId = circleId,
                senderId = currentUser.id,
                kind = "media",
                body = "${uris.size} Foto",
                mediaUrl = null,
                mediaKey = null,
                mimeType = "image/jpeg",
                fileName = "${uris.size} Foto",
                sizeBytes = 0L,
                localPath = primaryLocalPath,
                deliveredAt = null,
                readAt = null,
                insertedAt = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", java.util.Locale.US).format(java.util.Date())
            )

            withContext(Dispatchers.IO) {
                api.localStore.upsertMessages(listOf(tempMessage))
            }
            refreshMessagesLocal()

            withContext(Dispatchers.IO) {
                uris.forEachIndexed { idx, _ ->
                    val path = localPaths.getOrNull(idx)
                    if (path != null) {
                        val compressedFile = compressImageForUpload(File(path))
                        api.uploadMedia(compressedFile, compressedFile.name, "image/jpeg").onSuccess { uploaded ->
                            uploadedMediaList.add(uploaded)
                        }
                    }
                }
            }

            if (uploadedMediaList.isNotEmpty()) {
                val combinedUrls = uploadedMediaList.joinToString(",") { it.mediaUrl }
                val combinedKeys = uploadedMediaList.joinToString(",") { it.mediaKey }
                val combinedNames = "${uploadedMediaList.size} Foto"

                val uploaded = com.jetamp.syndicate_app.data.UploadedMedia(
                    mediaKey = combinedKeys,
                    mediaUrl = combinedUrls,
                    fileName = combinedNames,
                    mimeType = "image/jpeg",
                    sizeBytes = uploadedMediaList.sumOf { it.sizeBytes }
                )
                withContext(Dispatchers.IO) {
                    api.localStore.deleteMessageLocal(tempId)
                }
                api.sendMediaMessage(circleId, uploaded, primaryLocalPath.orEmpty())
                    .onSuccess { loadMessages() }
                    .onFailure { err -> _uiState.update { it.copy(statusNote = friendlyNote(err)) } }
            }
            _uiState.update { it.copy(uploading = false) }
        }
    }

    /**
     * Kirim ulang gambar yang sudah dianotasi (corat-coret) sebagai pesan media baru.
     * File berasal dari penampil gambar layar penuh.
     */
    fun sendAnnotatedImage(file: File, mimeType: String = "image/jpeg") {
        viewModelScope.launch {
            if (!ensureCircleReady()) return@launch
            val tempId = "opt_anno_${System.currentTimeMillis()}"
            val fileName = file.name
            val tempMessage = MessageItem(
                id = tempId,
                circleId = circleId,
                senderId = currentUser.id,
                kind = "media",
                body = fileName,
                mediaUrl = null,
                mediaKey = null,
                mimeType = mimeType,
                fileName = fileName,
                sizeBytes = file.length(),
                localPath = file.absolutePath,
                deliveredAt = null,
                readAt = null,
                insertedAt = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", java.util.Locale.US).format(java.util.Date())
            )

            withContext(Dispatchers.IO) {
                api.localStore.upsertMessages(listOf(tempMessage))
            }
            refreshMessagesLocal()

            runCatching {
                val uploaded = api.uploadMedia(file, fileName, mimeType).getOrThrow()
                api.sendMediaMessage(circleId, uploaded, file.absolutePath).getOrThrow()
            }.onSuccess {
                withContext(Dispatchers.IO) {
                    api.localStore.deleteMessageLocal(tempId)
                }
                loadMessages()
            }.onFailure { err ->
                _uiState.update { it.copy(statusNote = "Upload gagal: ${err.message}") }
            }
        }
    }

    fun deleteMessage(messageId: String, forEveryone: Boolean) {
        // Optimistic (belum terkirim) hanya perlu dihapus lokal.
        if (messageId.startsWith("opt_")) {
            cancelledOptIds.add(messageId)
            viewModelScope.launch {
                withContext(Dispatchers.IO) {
                    api.localStore.deleteMessageLocal(messageId)
                }
                refreshMessagesLocal()
            }
            return
        }
        viewModelScope.launch {
            // hideMessage mencatat id sebagai hidden agar re-fetch server
            // (polling / WebSocket) tidak memunculkan kembali pesan yang dihapus.
            withContext(Dispatchers.IO) {
                api.localStore.hideMessage(messageId, circleId)
            }
            refreshMessagesLocal()

            if (forEveryone) {
                api.deleteMessage(messageId).onFailure { err ->
                    _uiState.update { it.copy(statusNote = friendlyNote(err)) }
                }
            }
        }
    }

    fun resetPingFlash() {
        _uiState.update { it.copy(pingFlash = false) }
    }

    fun clearStatusNote() {
        _uiState.update { it.copy(statusNote = null) }
    }
}

class ChatRoomViewModelFactory(
    private val api: SyndicApiClient,
    private val currentUser: UserProfile,
    private val circle: CircleItem,
    private val initialDraft: String? = null
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        return ChatRoomViewModel(api, currentUser, circle, initialDraft) as T
    }
}
