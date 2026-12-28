@file:OptIn(FlowPreview::class)

package com.jetamp.syndicate_app.ui.viewmodel

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.jetamp.syndicate_app.data.CircleItem
import com.jetamp.syndicate_app.data.AttachmentPolicy
import com.jetamp.syndicate_app.data.ContactItem
import com.jetamp.syndicate_app.data.ContactUser
import com.jetamp.syndicate_app.data.MessageItem
import com.jetamp.syndicate_app.data.PeerProfileUpdate
import com.jetamp.syndicate_app.data.SyndicApiClient
import com.jetamp.syndicate_app.data.SyndicCrypt
import com.jetamp.syndicate_app.data.SyndicMicAvailability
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
import com.jetamp.syndicate_app.data.resolveDirectPeerUser
import com.jetamp.syndicate_app.data.roomType
import com.jetamp.syndicate_app.data.sendMediaMessage
import com.jetamp.syndicate_app.data.sendMessage
import com.jetamp.syndicate_app.data.sendPing
import com.jetamp.syndicate_app.data.sendVoiceMessage
import com.jetamp.syndicate_app.data.uploadEncryptedBlob
import com.jetamp.syndicate_app.data.uploadMedia
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicBoolean
import java.io.File

data class ChatRoomUiState(
    val messages: List<MessageItem> = emptyList(),
    val initialMessagesLoaded: Boolean = false,
    val input: String = "",
    val uploading: Boolean = false,
    val statusNote: String? = null,
    val showAddMember: Boolean = false,
    val acceptedContacts: List<ContactItem> = emptyList(),
    val peerUser: ContactUser? = null,
    /** Update realtime peer (presence/last seen/foto/nama) per userId. */
    val peerUpdates: Map<String, PeerProfileUpdate> = emptyMap(),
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

    /** Jenis ruang: "direct" (chat pribadi) atau "circle" (chat grup). */
    private val roomType: String get() = circle.roomType()

    private fun getLocalDecryptedMessages(circleId: String): List<MessageItem> {
        // Keep the local-first snapshot window identical to loadMessages(). If
        // refreshMessagesLocal() reads the default 50 while a network snapshot
        // has 500 rows, the UI alternates list sizes and repeatedly re-scrolls.
        val raw = api.localStore.getMessages(roomType, circleId, limit = 500)
        return raw.map { msg ->
            msg.copy(body = SyndicCrypt.decryptE2EE(msg.body, circleId))
        }
    }

    private val _uiState = MutableStateFlow(ChatRoomUiState(
        messages = getLocalDecryptedMessages(circleId),
        input = initialDraft.orEmpty(),
        initialMessagesLoaded = isDraft
    ))
    val uiState: StateFlow<ChatRoomUiState> = _uiState.asStateFlow()

    private val cancelledOptIds = mutableSetOf<String>()
    private val ensureRoomMutex = Mutex()
    private val textSendMutex = Mutex()
    private val attachmentSendInFlight = AtomicBoolean(false)
    private val messageLoadGeneration = AtomicLong(0L)
    private var directRoomMetadataLoaded = false
    private var initialMessageLoadRetries = 0
    private var wsManager: com.jetamp.syndicate_app.data.SyndicWebSocketManager? = null
    private var peerTypingJob: kotlinx.coroutines.Job? = null
    private var selfTypingJob: kotlinx.coroutines.Job? = null
    private var pollingJob: kotlinx.coroutines.Job? = null
    private var recorder: com.jetamp.syndicate_app.data.SyndicVoiceRecorder? = null
    private var recordTickerJob: kotlinx.coroutines.Job? = null

    // Ruang chat hanya boleh memicu polling, ACK delivered/read, dan WebSocket
    // saat benar-benar sedang ditampilkan. ViewModel dipertahankan Android per
    // circle id, jadi tanpa gerbang ini ruang yang sudah ditinggalkan tetap
    // mengirim read receipt (tampak "sudah dibaca" padahal belum dibuka).
    @Volatile
    private var isScreenVisible: Boolean = false
    private var pollTickCount: Int = 0

    // Debounced & Sampled Flow streams for high-performance network batching
    private val typingSignalFlow = MutableSharedFlow<Boolean>(
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    private val readAckFlow = MutableSharedFlow<String>(
        extraBufferCapacity = 64,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    private val deliveredAckFlow = MutableSharedFlow<String>(
        extraBufferCapacity = 64,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )

    init {
        resolvePeerUser()
        viewModelScope.launch {
            api.localStore.changes.collect { change ->
                val activeId = circleId
                if (change.roomId == null || change.roomId == activeId) refreshMessagesLocal()
            }
        }
        // Draft room belum punya circle di server: tunda polling & WebSocket sampai
        // circle benar-benar terbentuk (saat pesan pertama dikirim).
        if (!isDraft) {
            startPolling()
            startWebSocket()
        }
        setupDebouncedFlows()
    }

    /**
     * Dipanggil layar saat ruang chat muncul / menghilang. Saat tidak terlihat,
     * polling & WebSocket dihentikan sehingga tidak ada read receipt palsu dan
     * tidak ada beban jaringan dari ruang yang sudah ditinggalkan pengguna.
     */
    fun setRoomVisible(visible: Boolean) {
        if (isScreenVisible == visible) return
        isScreenVisible = visible
        if (visible) {
            if (!isDraft) {
                viewModelScope.launch { loadMessages() }
                startPolling()
                startWebSocket()
            }
        } else {
            stopRealtime()
        }
    }

    private fun stopRealtime() {
        pollingJob?.cancel()
        pollingJob = null
        wsManager?.disconnect()
        wsManager = null
    }

    /**
     * Pastikan circle sungguhan sudah ada sebelum mengirim pesan. Untuk ruang draft,
     * ini membuat circle direct ke server sekali lalu memulai polling + WebSocket.
     * Mengembalikan false (dan menampilkan catatan status) bila gagal.
     */
    private suspend fun ensureCircleReady(): Boolean {
        if (!isDraft) return true
        return ensureRoomMutex.withLock {
          if (!isDraft) return@withLock true
          val peerId = circle.draftPeerId()
          if (peerId == null) {
              isDraft = false
              return@withLock true
          }
          api.ensureDirectCircle(
            targetUserId = peerId,
            fallbackPeer = circle.members.firstOrNull { it.id == peerId }
          ).fold(
            onSuccess = { real ->
                val previousId = activeCircleId
                activeCircleId = real.id
                isDraft = false
                withContext(Dispatchers.IO) {
                    api.localStore.getMessages(roomType, previousId, limit = 500).forEach { cached ->
                        if (cached.id.startsWith("opt_")) {
                            api.localStore.moveMessageToRoom(cached.id, roomType, real.id)
                        }
                    }
                }
                refreshMessagesLocal()
                if (isScreenVisible) {
                    startPolling()
                    startWebSocket()
                }
                true
            },
            onFailure = { err ->
                _uiState.update { it.copy(statusNote = friendlyNote(err) ?: "Gagal memulai chat.") }
                false
            }
          )
        }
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
                .collect { msgId ->
                    api.ackMessage(msgId, "read")
                }
        }

        viewModelScope.launch(Dispatchers.IO) {
            deliveredAckFlow.collect { msgId ->
                api.ackMessage(msgId, "delivered")
            }
        }
    }

    private fun startWebSocket() {
        wsManager?.disconnect()
        wsManager = api.connectCircleWebSocket(
            roomType = roomType,
            circleId = circleId,
            currentUserId = currentUser.id,
            onNewMessage = { viewModelScope.launch { loadMessages() } },
            onMessageAcked = { messageId, deliveredAt, readAt ->
                val message = _uiState.value.messages.firstOrNull {
                    it.id == messageId && it.senderId == currentUser.id
                }
                if (message != null) {
                    val updated = message.copy(
                        deliveredAt = deliveredAt ?: message.deliveredAt,
                        readAt = readAt ?: message.readAt
                    )
                    _uiState.update { state ->
                        state.copy(
                            messages = state.messages.map { if (it.id == messageId) updated else it }
                        )
                    }
                }
                // ACK events can beat the POST /messages response. Store even
                // when the canonical bubble is not in UI/SQLite yet so the ACK
                // is merged when the optimistic row is reconciled.
                viewModelScope.launch(Dispatchers.IO) {
                    api.localStore.updateMessageAcknowledgement(messageId, deliveredAt, readAt)
                }
            },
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
            onPresenceUpdated = { userId, presence, lastSeenAt ->
                // Perbarui status peer secara realtime; server sudah menyaring
                // berdasarkan setelan privacy sehingga nilai ini aman ditampilkan.
                if (userId != currentUser.id) {
                    applyPeerUpdate(
                        PeerProfileUpdate(
                            userId = userId,
                            presence = presence,
                            lastSeenAt = lastSeenAt
                        )
                    )
                }
            },
            onProfileUpdated = { update ->
                // Peer mengganti foto/nama/status profil: terapkan segera agar UI
                // tidak menampilkan data basi (mis. display picture lama).
                if (update.userId != currentUser.id) applyPeerUpdate(update)
            }
        )
    }

    /**
     * Menggabungkan update realtime (WS) ke peta [ChatRoomUiState.peerUpdates]
     * lalu menerapkannya ke [ChatRoomUiState.peerUser]. Snapshot server (anggota
     * circle / kontak) tidak boleh menimpa nilai realtime ini lagi — pemetaan
     * ini diterapkan ulang setiap kali snapshot baru masuk (lihat [applyPeerSnapshot]).
     */
    private fun applyPeerUpdate(update: PeerProfileUpdate) {
        _uiState.update { state ->
            val updates = mergePeerUpdate(state.peerUpdates, update)
            val peer = state.peerUser
            if (peer != null && peer.id == update.userId) {
                state.copy(peerUpdates = updates, peerUser = applyUpdate(peer, update))
            } else {
                state.copy(peerUpdates = updates)
            }
        }
    }

    private fun mergePeerUpdate(
        existing: Map<String, PeerProfileUpdate>,
        update: PeerProfileUpdate
    ): Map<String, PeerProfileUpdate> {
        val prev = existing[update.userId]
        val merged = if (prev == null) update else PeerProfileUpdate(
            userId = update.userId,
            displayName = update.displayName ?: prev.displayName,
            avatarUrl = update.avatarUrl ?: prev.avatarUrl,
            presence = update.presence ?: prev.presence,
            lastSeenAt = update.lastSeenAt ?: prev.lastSeenAt
        )
        return existing + (update.userId to merged)
    }

    private fun applyUpdate(peer: ContactUser, update: PeerProfileUpdate): ContactUser = peer.copy(
        displayName = update.displayName?.takeIf { it.isNotBlank() } ?: peer.displayName,
        avatarUrl = update.avatarUrl ?: peer.avatarUrl,
        presence = update.presence ?: peer.presence,
        lastSeenAt = update.lastSeenAt ?: peer.lastSeenAt
    )

    /** Snapshot baru peer + update realtime yang sudah terkumpul -> peer final. */
    private fun applyPeerSnapshot(
        snapshot: ContactUser?,
        updates: Map<String, PeerProfileUpdate>
    ): ContactUser? {
        if (snapshot == null) return null
        val update = updates[snapshot.id] ?: return snapshot
        return applyUpdate(snapshot, update)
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
        val localPeer = resolveDirectPeerUser(
            circle = circle,
            currentUserId = currentUser.id,
            contacts = emptyList(),
            messages = _uiState.value.messages
        )
        if (localPeer != null) {
            _uiState.update { it.copy(peerUser = localPeer) }
        }

        viewModelScope.launch {
            val accepted = api.listContacts()
                .getOrElse { emptyList() }
                .filter { it.status == "accepted" }
            _uiState.update { state ->
                val resolvedPeer = resolveDirectPeerUser(
                    circle = circle,
                    currentUserId = currentUser.id,
                    contacts = accepted,
                    messages = state.messages
                )
                val mergedPeer = applyPeerSnapshot(resolvedPeer ?: state.peerUser, state.peerUpdates)
                state.copy(
                    acceptedContacts = accepted,
                    peerUser = mergedPeer ?: state.peerUser
                )
            }
        }
    }

    private fun startPolling() {
        pollingJob?.cancel()
        pollTickCount = 0
        pollingJob = viewModelScope.launch {
            while (true) {
                delay(15000)
                // Snapshot kontak juga ikut diperbarui secara berkala (setiap ~60 dtk)
                // agar perubahan foto profil / nama / last seen peer terlihat meski
                // event realtime WebSocket luput (mis. socket sempat putus).
                pollTickCount += 1
                if (pollTickCount % 4 == 0) refreshContactsSnapshot()
                loadMessages()
            }
        }
    }

    /** Ambil ulang daftar kontak accepted lalu gabungkan dengan update realtime. */
    private fun refreshContactsSnapshot() {
        viewModelScope.launch {
            val accepted = api.listContacts()
                .getOrElse { emptyList() }
                .filter { it.status == "accepted" }
            _uiState.update { state ->
                val peerSnapshot = resolveDirectPeerUser(
                    circle = circle,
                    currentUserId = currentUser.id,
                    contacts = accepted,
                    messages = state.messages
                )
                val mergedPeer = applyPeerSnapshot(
                    peerSnapshot ?: state.peerUser,
                    state.peerUpdates
                )
                state.copy(
                    acceptedContacts = accepted,
                    peerUser = mergedPeer ?: state.peerUser
                )
            }
        }
    }

    fun refreshMessagesLocal() {
        if (api.isRoomDeleted(roomType, circleId)) {
            _uiState.update { it.copy(messages = emptyList()) }
            return
        }
        val decrypted = getLocalDecryptedMessages(circleId)
        _uiState.update { it.copy(messages = decrypted) }
    }

    suspend fun loadMessages() {
        // Ruang draft belum punya circle di server -> belum ada yang bisa dimuat.
        if (isDraft) return
        if (api.isRoomDeleted(roomType, circleId)) {
            withContext(Dispatchers.IO) {
                synchronized(api.circleDataLock) {
                    api.localStore.deleteCircleLocal(circleId)
                }
            }
            _uiState.update { it.copy(messages = emptyList(), statusNote = null) }
            _uiState.update { it.copy(initialMessagesLoaded = true) }
            return
        }
        val requestedCircleId = circleId
        val generation = messageLoadGeneration.incrementAndGet()
        // Notification taps can open a direct room before its row is present in
        // SQLite. Refresh that identity first so the incoming message and its
        // preview have a room row even when this is the recipient's first open.
        if (roomType == "direct" && !directRoomMetadataLoaded) {
            directRoomMetadataLoaded = api.listCircles().isSuccess
        }
        api.listMessages(roomType, requestedCircleId).onSuccess { list ->
            if (list.isNotEmpty()) initialMessageLoadRetries = 0
            if (generation != messageLoadGeneration.get() || requestedCircleId != circleId) return@onSuccess
            if (api.isRoomDeleted(roomType, circleId)) {
                _uiState.update { it.copy(messages = emptyList(), statusNote = null, initialMessagesLoaded = true) }
                return@onSuccess
            }
            // Server terjangkau kembali -> catatan "time out" dibersihkan dan
            // pesan yang sebelumnya gagal dikirim dicoba ulang otomatis.
            autoRecoverFailedMessages()
            if (api.isRoomDeleted(roomType, circleId)) {
                _uiState.update { it.copy(messages = emptyList(), statusNote = null, initialMessagesLoaded = true) }
                return@onSuccess
            }
            val decryptedList = list.map { msg ->
                msg.copy(body = SyndicCrypt.decryptE2EE(msg.body, circleId))
            }

            val currentOptimistic = withContext(Dispatchers.IO) {
                api.localStore.getMessages(roomType, requestedCircleId, limit = 500)
                    .filter { it.id.startsWith("opt_text_") && it.deliveredAt == "sent" }
                    .map { msg -> msg.copy(body = SyndicCrypt.decryptE2EE(msg.body, requestedCircleId)) }
            }
            val canonical = decryptedList.filterNot { it.id.startsWith("opt_") }.toMutableList()
            val reconciledIds = mutableSetOf<String>()
            currentOptimistic.forEach { pending ->
                val matchIndex = canonical.indexOfFirst {
                    it.senderId == pending.senderId && it.kind == pending.kind && it.body == pending.body &&
                        messageTimestamp(it.insertedAt) >= messageTimestamp(pending.insertedAt) - 300_000L
                }
                if (matchIndex >= 0) {
                    canonical.removeAt(matchIndex)
                    reconciledIds += pending.id
                }
            }
            if (reconciledIds.isNotEmpty()) {
                withContext(Dispatchers.IO) { reconciledIds.forEach { api.localStore.deleteMessageLocal(it) } }
            }
            val visibleMessages = withContext(Dispatchers.IO) {
                api.localStore.getMessages(roomType, requestedCircleId, limit = 500)
            }.map { msg -> msg.copy(body = SyndicCrypt.decryptE2EE(msg.body, requestedCircleId)) }
            if (generation != messageLoadGeneration.get() || requestedCircleId != circleId) return@onSuccess

            val prevLastPing = _uiState.value.messages.lastOrNull { it.kind == "ping" && it.senderId != currentUser.id }?.id
            val newLastPing = visibleMessages.lastOrNull { it.kind == "ping" && it.senderId != currentUser.id }?.id
            val shouldFlash = newLastPing != null && newLastPing != prevLastPing && _uiState.value.messages.isNotEmpty()
            val currentState = _uiState.value
            val resolvedPeer = resolveDirectPeerUser(
                circle = circle,
                currentUserId = currentUser.id,
                contacts = currentState.acceptedContacts,
                messages = visibleMessages
            )
            // Update realtime (WS) selalu menang atas snapshot agar perubahan
            // presence/last seen/foto tidak "kembali" ke data basi setiap poll.
            val mergedPeer = applyPeerSnapshot(
                resolvedPeer ?: currentState.peerUser,
                currentState.peerUpdates
            )

            if (visibleMessages != currentState.messages ||
                shouldFlash ||
                (mergedPeer != null && mergedPeer != currentState.peerUser)
            ) {
                _uiState.update {
                    it.copy(
                        messages = visibleMessages,
                        pingFlash = shouldFlash,
                        peerUser = mergedPeer ?: it.peerUser,
                        initialMessagesLoaded = true
                    )
                }
            } else {
                _uiState.update { it.copy(initialMessagesLoaded = true) }
            }

            // Read/delivered receipt hanya boleh dikirim saat ruang chat benar-benar
            // terlihat pengguna; kalau tidak, pengirim melihat centang biru palsu.
            val incoming = visibleMessages.filter { it.senderId != currentUser.id }
            val unread = incoming.filter { it.readAt == null }
            val readAckIds = if (currentUser.readReceiptsEnabled) unread.mapTo(mutableSetOf()) { it.id } else emptySet()
            if (isScreenVisible) {
                incoming.filter { it.deliveredAt == null }.forEach { msg ->
                    if (msg.id !in readAckIds) deliveredAckFlow.tryEmit(msg.id)
                }
            }
            if (unread.isNotEmpty() && isScreenVisible) {
                // Tandai sudah dibaca secara lokal agar badge "belum dibaca" tetap akurat
                // meski laporan dibaca ke server dimatikan.
                withContext(Dispatchers.IO) {
                    api.localStore.markIncomingMessagesReadLocal(roomType, circleId, currentUser.id)
                }
                // Kirim laporan dibaca ke server hanya bila fitur read receipt diaktifkan.
                if (currentUser.readReceiptsEnabled) {
                    unread.forEach { msg -> readAckFlow.tryEmit(msg.id) }
                }
            }
            if (
                roomType == "direct" && list.isEmpty() &&
                api.localStore.getMessages(roomType, requestedCircleId).isEmpty() &&
                isScreenVisible && initialMessageLoadRetries < 2
            ) {
                // A newly-created direct room and its first message can become
                // visible on separate backend reads. Retry the empty first
                // snapshot briefly so notification-open does not strand a blank room.
                val retryDelay = 900L shl initialMessageLoadRetries
                initialMessageLoadRetries++
                viewModelScope.launch {
                    delay(retryDelay)
                    if (isScreenVisible && requestedCircleId == circleId) loadMessages()
                }
            }
        }.onFailure {
            if (api.isRoomDeleted(roomType, circleId)) {
                _uiState.update { it.copy(messages = emptyList(), statusNote = null) }
            }
            _uiState.update { it.copy(initialMessagesLoaded = true) }
            if (isScreenVisible && initialMessageLoadRetries < 3) {
                val retryDelay = 700L shl initialMessageLoadRetries
                initialMessageLoadRetries++
                viewModelScope.launch {
                    delay(retryDelay)
                    if (isScreenVisible && requestedCircleId == circleId) loadMessages()
                }
            }
        }
    }

    private fun messageTimestamp(value: String): Long = runCatching {
        java.time.Instant.parse(value).toEpochMilli()
    }.recoverCatching {
        java.time.OffsetDateTime.parse(value).toInstant().toEpochMilli()
    }.getOrDefault(Long.MIN_VALUE)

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
        val recoveredCircle = api.ensureDirectCircle(
            targetUserId = peerId,
            fallbackPeer = circle.members.firstOrNull { it.id == peerId }
        ).getOrElse { return false }
        if (recoveredCircle.id == failedCircleId) return false

        pollingJob?.cancel()
        wsManager?.disconnect()
        activeCircleId = recoveredCircle.id
        isDraft = false
        if (isScreenVisible) {
            startPolling()
            startWebSocket()
        }

        val recoveredMessage = tempMessage.copy(circleId = recoveredCircle.id)
        withContext(Dispatchers.IO) {
            api.localStore.moveMessageToRoom(tempId, roomType, recoveredCircle.id)
        }
        refreshMessagesLocal()

        return api.sendMessage(
            roomType,
            recoveredCircle.id,
            SyndicCrypt.encryptE2EE(text, recoveredCircle.id)
        ).fold(
            onSuccess = { canonical ->
                withContext(Dispatchers.IO) {
                    api.localStore.replaceOptimisticMessage(tempId, canonical)
                }
                refreshMessagesLocal()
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

        // Shortcut PING!!!: cukup ketik "p" / "P" (non case-sensitive) lalu kirim.
        // Berlaku untuk chat pribadi maupun circle (grup).
        if (rawText.equals("p", ignoreCase = true)) {
            sendPingShortcut()
            return
        }

        val reply = _uiState.value.replyingTo
        val text = if (reply != null) {
            // Format kutipan: [Balas ke: senderId|kind|mediaUrl|mediaKey|preview]
            // senderId dipakai untuk menampilkan label "You" saat yang dibalas
            // adalah pesan sendiri; mediaUrl/mediaKey dipakai untuk pratinjau foto.
            val previewBody = when {
                reply.kind == "media" -> reply.fileName ?: reply.body
                reply.kind == "ping" -> "PING!!!"
                else -> {
                    // Dekripsi isi sebelum membuat preview kutipan agar bubble
                    // "Balas" tidak menampilkan ciphertext base64 (mis. pada
                    // pesan yang isinya emoji atau karakter non-ASCII lain).
                    val plainBody = SyndicCrypt.decryptE2EE(reply.body, circleId)
                    plainBody
                }
            }
            // Flatten nested reply previews before putting them in the wire
            // header. Otherwise an older `]\n` terminates the new header and
            // exposes its message UUID as ordinary bubble text.
            val preview = if (previewBody.startsWith("[Balas ke:") && previewBody.contains("]\n")) {
                previewBody.substringAfterLast("]\n")
            } else previewBody
            val safePreview = preview.replace(Regex("[\\r\\n\\[\\]]"), " ").trim().take(80)
            "[Balas ke: ${reply.id}|${reply.senderId}|${reply.kind}|${reply.mediaUrl.orEmpty()}|${reply.mediaKey.orEmpty()}|$safePreview]\n$rawText"
        } else {
            rawText
        }

        _uiState.update { it.copy(input = "", replyingTo = null) }
        viewModelScope.launch {
            val tempId = "opt_text_${java.util.UUID.randomUUID()}"
            val tempMessage = MessageItem(
                id = tempId,
                roomType = roomType,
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
                insertedAt = com.jetamp.syndicate_app.ui.components.nowUtcIso()
            )

            withContext(Dispatchers.IO) {
                api.localStore.upsertMessages(listOf(tempMessage))
            }
            refreshMessagesLocal()

            textSendMutex.withLock {
            // Show SQLite state immediately; ensuring a newly-created direct room
            // may need network access and must not delay the sender's own bubble.
            if (!ensureCircleReady()) {
                withContext(Dispatchers.IO) {
                    api.localStore.updateMessageAcknowledgement(tempId, "failed", null)
                }
                refreshMessagesLocal()
                _uiState.update { it.copy(input = rawText, replyingTo = reply) }
                return@withLock
            }
            val roomMessage = tempMessage.copy(circleId = circleId)
            withContext(Dispatchers.IO) {
                api.localStore.moveMessageToRoom(tempId, roomType, circleId)
            }
            refreshMessagesLocal()
            val e2eePayload = SyndicCrypt.encryptE2EE(text, circleId)

                api.sendMessage(roomType, circleId, e2eePayload)
                .onSuccess { canonical ->
                    withContext(Dispatchers.IO) {
                        api.localStore.replaceOptimisticMessage(tempId, canonical)
                    }
                    refreshMessagesLocal()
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
                                tempMessage = roomMessage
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
    }

    /**
     * Dipanggil saat server berhasil dijangkau kembali. Menghapus catatan "time out"
     * yang tersisa dan mengirim ulang pesan yang berstatus gagal agar tidak
     * menggantung selamanya setelah koneksi pulih.
     */
    private suspend fun autoRecoverFailedMessages() {
        val failed = withContext(Dispatchers.IO) {
            api.localStore.getMessages(roomType, circleId).filter { it.deliveredAt == "failed" }
        }
        if (failed.isNotEmpty()) {
            var anyRecovered = false
            failed.forEach { msg ->
                val payload = SyndicCrypt.encryptE2EE(msg.body, circleId)
                api.sendMessage(roomType, circleId, payload).onSuccess { canonical ->
                    withContext(Dispatchers.IO) { api.localStore.replaceOptimisticMessage(msg.id, canonical) }
                    anyRecovered = true
                }
            }
            if (anyRecovered) refreshMessagesLocal()
        }
        if (_uiState.value.statusNote != null) {
            _uiState.update { it.copy(statusNote = null) }
        }
    }

    /** Hindari menampilkan detail jaringan internal seperti hostname dan URL ke pengguna. */
    private fun friendlyNote(err: Throwable): String? {
        val causes = generateSequence(err) { it.cause }.toList()
        val messages = causes.mapNotNull { it.message?.takeIf(String::isNotBlank) }
        val msg = messages.firstOrNull().orEmpty()
        val fullMessage = messages.joinToString(" ")
        val isNetwork = causes.any {
            it is java.net.UnknownHostException ||
                it is java.net.ConnectException ||
                it is java.net.SocketTimeoutException
        } || listOf(
            "unable to resolve host",
            "no address associated with hostname",
            "failed to connect",
            "network is unreachable",
            "temporary failure in name resolution",
            "timed out",
            "timeout"
        ).any { fullMessage.contains(it, ignoreCase = true) }
        return when {
            isNetwork -> "Koneksi ke server bermasalah. Periksa jaringan Anda dan coba lagi."
            else -> msg.ifBlank { null }
        }
    }

    fun retryMessage(message: MessageItem) {
        viewModelScope.launch {
            val e2eePayload = SyndicCrypt.encryptE2EE(message.body, circleId)

            api.sendMessage(roomType, circleId, e2eePayload)
                .onSuccess { canonical ->
                    withContext(Dispatchers.IO) {
                        api.localStore.replaceOptimisticMessage(message.id, canonical)
                    }
                    refreshMessagesLocal()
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
            api.sendPing(roomType, circleId)
                .onSuccess { loadMessages() }
                .onFailure { err -> _uiState.update { it.copy(statusNote = friendlyNote(err)) } }
        }
    }

    /**
     * PING!!! via shortcut ketikan "p"/"P": input & mode balasan dibersihkan lebih
     * dulu (PING tidak membawa konteks balasan), lalu dispatch PING seperti biasa.
     * Bila pengiriman gagal, input tidak dikembalikan menjadi teks "p" — cukup
     * catatan status yang ditampilkan; pengguna bisa menekan ulang tombol PING.
     */
    private fun sendPingShortcut() {
        _uiState.update { it.copy(input = "", replyingTo = null) }
        sendPing(onPingSent = {})
    }

    private fun compressImageForUpload(inputFile: File): File {
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(inputFile.absolutePath, bounds)
            val maxDim = maxOf(bounds.outWidth, bounds.outHeight)
            if (maxDim <= 2560) return inputFile
            var sampleSize = 1
            while (maxDim / sampleSize > 5120) {
                sampleSize *= 2
            }
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = android.graphics.Bitmap.Config.ARGB_8888
            }
            val decoded = BitmapFactory.decodeFile(inputFile.absolutePath, opts) ?: return inputFile
            val scale = minOf(1f, 2560f / maxOf(decoded.width, decoded.height))
            val bitmap = if (scale < 1f) {
                android.graphics.Bitmap.createScaledBitmap(
                    decoded,
                    (decoded.width * scale).toInt().coerceAtLeast(1),
                    (decoded.height * scale).toInt().coerceAtLeast(1),
                    true
                ).also { if (it !== decoded) decoded.recycle() }
            } else decoded
            val compressedFile = File(inputFile.parentFile, "compressed_${System.currentTimeMillis()}_${inputFile.name}")
            compressedFile.outputStream().use { out ->
                bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 92, out)
            }
            bitmap.recycle()
            compressedFile
        }.getOrDefault(inputFile)
    }

    // ------------------------------------------------------------------
    // Voice note: rekam, kirim (E2EE + presigned upload), batal
    // ------------------------------------------------------------------

    /** Tampilkan peringatan bila mikrofon sedang dipakai (info dari Android). */
    fun warnIfMicInUse(): Boolean {
        SyndicMicAvailability.micInUseReason(api.appContext)?.let { reason ->
            _uiState.update { it.copy(statusNote = reason) }
            return true
        }
        return false
    }

    /** Mulai merekam voice note (izin RECORD_AUDIO harus diminta UI lebih dulu). */
    fun startVoiceRecording() {
        if (_uiState.value.isRecording) return
        // Peringatan VN: tolak merekam bila mic sedang dipakai proses lain
        // (panggilan telepon, mode komunikasi suara, sesi rekaman aktif).
        if (warnIfMicInUse()) return
        val rec = SyndicVoiceRecorder(api.appContext)
        if (!runCatching { rec.start() }.getOrDefault(false)) {
            _uiState.update {
                it.copy(
                    statusNote =
                        "Tidak bisa merekam voice note. Mic mungkin sedang dipakai aplikasi lain."
                )
            }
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
            val tempId = "opt_voice_${java.util.UUID.randomUUID()}"
            val label = "Pesan Suara (${formatVoiceDuration(result.durationMs)})"
            val tempMessage = MessageItem(
                id = tempId,
                roomType = roomType,
                circleId = circleId,
                senderId = currentUser.id,
                kind = "voice",
                body = label,
                mimeType = result.mimeType,
                sizeBytes = result.sizeBytes,
                localPath = result.file.absolutePath,
                insertedAt = com.jetamp.syndicate_app.ui.components.nowUtcIso(),
                durationMs = result.durationMs,
                waveform = result.waveform,
                localPaths = listOf(result.file.absolutePath)
            )

            withContext(Dispatchers.IO) {
                api.localStore.upsertMessages(listOf(tempMessage))
            }
            refreshMessagesLocal()

            if (!ensureCircleReady()) {
                withContext(Dispatchers.IO) { api.localStore.updateMessageAcknowledgement(tempId, "failed", null) }
                refreshMessagesLocal()
                return@launch
            }

            runCatching {
                val plainBytes = withContext(Dispatchers.IO) { result.file.readBytes() }
                val encrypted = SyndicVoiceCrypto.encrypt(plainBytes)
                val slot = api.presignVoiceUpload(result.mimeType).getOrThrow()
                api.uploadEncryptedBlob(slot.uploadUrl, encrypted.bytes).getOrThrow()
                api.sendVoiceMessage(
                    roomType = roomType,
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
            }.onSuccess { canonical ->
                withContext(Dispatchers.IO) {
                    api.localStore.replaceOptimisticMessage(tempId, canonical)
                }
                refreshMessagesLocal()
            }.onFailure { err ->
                withContext(Dispatchers.IO) { api.localStore.updateMessageAcknowledgement(tempId, "failed", null) }
                refreshMessagesLocal()
                val note = friendlyNote(err) ?: "Gagal mengirim voice note. Coba lagi."
                _uiState.update { it.copy(statusNote = "Gagal mengirim voice note: $note") }
            }
        }
    }

    fun sendAttachment(uri: Uri) {
        if (!attachmentSendInFlight.compareAndSet(false, true)) return
        viewModelScope.launch {
            _uiState.update { it.copy(uploading = true) }
            try {
                val (cachedFile, resolvedName, suppliedMimeType) = withContext(Dispatchers.IO) {
                    api.localStore.cacheFileFromUri(uri, "attachment")
                }
                val mimeType = AttachmentPolicy.normalize(resolvedName, suppliedMimeType)
                if (mimeType == null) {
                    cachedFile.delete()
                    _uiState.update {
                        it.copy(statusNote = "Format file tidak didukung. Gunakan PDF, PNG, HEIC, JPG, MP4, HEVC, MP3, M4A, OGG, WAV, atau GIF.")
                    }
                    return@launch
                }

                val tempId = "opt_${java.util.UUID.randomUUID()}"
                val tempMessage = MessageItem(
                    id = tempId,
                    roomType = roomType,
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
                    insertedAt = com.jetamp.syndicate_app.ui.components.nowUtcIso(),
                    localPaths = listOf(cachedFile.absolutePath)
                )

                withContext(Dispatchers.IO) {
                    api.localStore.upsertMessages(listOf(tempMessage))
                }
                refreshMessagesLocal()

                if (!ensureCircleReady()) {
                    withContext(Dispatchers.IO) { api.localStore.updateMessageAcknowledgement(tempId, "failed", null) }
                    refreshMessagesLocal()
                    return@launch
                }

                runCatching {
                    val fileToUpload = if (mimeType == "image/jpeg" && !resolvedName.startsWith("cam_")) {
                        compressImageForUpload(cachedFile)
                    } else {
                        cachedFile
                    }
                    val uploaded = api.uploadMedia(fileToUpload, resolvedName, mimeType).getOrThrow()
                    if (tempId in cancelledOptIds) return@runCatching
                    api.sendMediaMessage(roomType, circleId, uploaded, cachedFile.absolutePath).getOrThrow()
                }.onSuccess {
                    if (tempId !in cancelledOptIds) {
                        withContext(Dispatchers.IO) { api.localStore.deleteMessageLocal(tempId) }
                        loadMessages()
                    }
                }.onFailure { err ->
                    if (tempId !in cancelledOptIds) {
                        withContext(Dispatchers.IO) { api.localStore.updateMessageAcknowledgement(tempId, "failed", null) }
                        refreshMessagesLocal()
                        val note = friendlyNote(err) ?: "Gagal mengunggah lampiran. Coba lagi."
                        _uiState.update { it.copy(statusNote = note) }
                    }
                }
            } catch (err: Throwable) {
                if (err is CancellationException) throw err
                _uiState.update { it.copy(statusNote = friendlyNote(err) ?: "Gagal mengunggah lampiran. Coba lagi.") }
            } finally {
                attachmentSendInFlight.set(false)
                _uiState.update { it.copy(uploading = false) }
            }
        }
    }

    fun sendMultiplePhotos(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            _uiState.update { it.copy(uploading = true) }
            val uploadedMediaList = mutableListOf<com.jetamp.syndicate_app.data.UploadedMedia>()
            val localPaths = mutableListOf<String>()
            val tempId = "opt_multi_${java.util.UUID.randomUUID()}"
            var primaryLocalPath: String? = null

            val cacheFailure = runCatching {
                withContext(Dispatchers.IO) {
                    uris.forEachIndexed { idx, uri ->
                        val (cachedFile, resolvedName, suppliedMime) = api.localStore.cacheFileFromUri(uri, "photo_$idx.jpg")
                        val supportedMime = AttachmentPolicy.normalize(resolvedName, suppliedMime)
                        if (supportedMime?.startsWith("image/") != true || supportedMime == "image/gif") {
                            cachedFile.delete()
                            error("Pilih foto PNG, HEIC, HEIF, JPG, atau JPEG. GIF dikirim satu per satu agar animasinya tetap utuh.")
                        }
                        localPaths.add(cachedFile.absolutePath)
                        if (idx == 0) primaryLocalPath = cachedFile.absolutePath
                    }
                }
            }.exceptionOrNull()
            if (cacheFailure != null || localPaths.isEmpty()) {
                withContext(Dispatchers.IO) { localPaths.forEach { File(it).delete() } }
                _uiState.update {
                    it.copy(
                        uploading = false,
                        statusNote = cacheFailure?.message ?: "Tidak dapat membaca foto yang dipilih. Coba pilih ulang."
                    )
                }
                return@launch
            }

            val tempMessage = MessageItem(
                id = tempId,
                roomType = roomType,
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
                insertedAt = com.jetamp.syndicate_app.ui.components.nowUtcIso(),
                localPaths = localPaths
            )

            withContext(Dispatchers.IO) {
                api.localStore.upsertMessages(listOf(tempMessage))
            }
            refreshMessagesLocal()

            if (!ensureCircleReady()) {
                withContext(Dispatchers.IO) { api.localStore.updateMessageAcknowledgement(tempId, "failed", null) }
                refreshMessagesLocal()
                _uiState.update { it.copy(uploading = false) }
                return@launch
            }

            withContext(Dispatchers.IO) {
                localPaths.forEach { path ->
                    runCatching {
                        val cachedFile = File(path)
                        val supportedMime = AttachmentPolicy.normalize(cachedFile.name, null)
                            ?: error("Format foto tidak didukung.")
                        val fileToUpload = if (supportedMime == "image/jpeg") compressImageForUpload(cachedFile) else cachedFile
                        api.uploadMedia(fileToUpload, cachedFile.name, supportedMime).getOrThrow()
                    }.onSuccess(uploadedMediaList::add)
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
                    mimeType = uploadedMediaList.map { it.mimeType }.distinct().singleOrNull() ?: "image/jpeg",
                    sizeBytes = uploadedMediaList.sumOf { it.sizeBytes }
                )
                api.sendMediaMessage(roomType, circleId, uploaded, primaryLocalPath.orEmpty())
                    .onSuccess {
                        withContext(Dispatchers.IO) { api.localStore.deleteMessageLocal(tempId) }
                        refreshMessagesLocal()
                    }
                    .onFailure { err ->
                        withContext(Dispatchers.IO) { api.localStore.updateMessageAcknowledgement(tempId, "failed", null) }
                        refreshMessagesLocal()
                        _uiState.update { it.copy(statusNote = friendlyNote(err)) }
                    }
            }
            if (uploadedMediaList.isEmpty()) {
                withContext(Dispatchers.IO) { api.localStore.updateMessageAcknowledgement(tempId, "failed", null) }
                refreshMessagesLocal()
                _uiState.update { it.copy(uploading = false, statusNote = "Foto gagal diunggah. Periksa koneksi lalu coba lagi.") }
            } else {
                _uiState.update { it.copy(uploading = false) }
            }
        }
    }

    /**
     * Kirim ulang gambar yang sudah dianotasi (corat-coret) sebagai pesan media baru.
     * File berasal dari penampil gambar layar penuh.
     */
    fun sendAnnotatedImage(file: File, mimeType: String = "image/jpeg") {
        viewModelScope.launch {
            if (!file.isFile || file.length() <= 0L) {
                _uiState.update { it.copy(statusNote = "Gambar coretan tidak tersedia. Buka gambar lalu coba kirim lagi.") }
                return@launch
            }
            val resolvedMime = AttachmentPolicy.normalize(file.name, mimeType)
            if (resolvedMime != "image/jpeg") {
                _uiState.update { it.copy(statusNote = "Gambar hasil coretan harus berformat JPEG.") }
                return@launch
            }
            val isValidImage = withContext(Dispatchers.IO) {
                val imageBounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                android.graphics.BitmapFactory.decodeFile(file.absolutePath, imageBounds)
                imageBounds.outWidth > 0 && imageBounds.outHeight > 0
            }
            if (!isValidImage) {
                _uiState.update { it.copy(statusNote = "File gambar coretan tidak valid.") }
                return@launch
            }
            // Use the exact same local-cache/encrypt/upload/optimistic-message
            // path as a normal attachment. The previous annotation-only path
            // could leave a local bubble while its media metadata was racing
            // with the room refresh, especially for the sender's own photo.
            sendAttachment(Uri.fromFile(file))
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
