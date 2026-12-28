package com.jetamp.syndicate_app.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.withContext
import com.jetamp.syndicate_app.data.CircleItem
import com.jetamp.syndicate_app.data.ContactItem
import com.jetamp.syndicate_app.data.ContactUser
import com.jetamp.syndicate_app.data.MessageItem
import com.jetamp.syndicate_app.data.SyndicApiClient
import com.jetamp.syndicate_app.data.SyndicCrypt
import com.jetamp.syndicate_app.data.createCircle
import com.jetamp.syndicate_app.data.deleteCircle
import com.jetamp.syndicate_app.data.listCircles
import com.jetamp.syndicate_app.data.listContacts
import com.jetamp.syndicate_app.data.resolveDirectPeerUser
import com.jetamp.syndicate_app.data.roomType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.debounce
import java.util.concurrent.atomic.AtomicLong

enum class ChatFilter {
    ALL, DIRECT, GROUP, UNREAD
}

data class ChatsUiState(
    val circles: List<CircleItem> = emptyList(),
    val contacts: List<ContactItem> = emptyList(),
    val peerMap: Map<String, ContactUser> = emptyMap(),
    val lastMessageMap: Map<String, MessageItem> = emptyMap(),
    val unreadMap: Map<String, Boolean> = emptyMap(),
    val searchQuery: String = "",
    val filterTab: ChatFilter = ChatFilter.ALL,
    val showCreate: Boolean = false,
    val showArchived: Boolean = false,
    val newCircleName: String = "",
    val error: String? = null,
    val isLoading: Boolean = false
)

@OptIn(FlowPreview::class)
class ChatsViewModel(
    private val api: SyndicApiClient,
    private val currentUserId: String
) : ViewModel() {

    // Concurrent because local-store changes are collected while delete/create
    // completions can update the list from other coroutines.
    private val deletedCircleIds = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val localSnapshotGeneration = AtomicLong(0L)

    private val _uiState = MutableStateFlow(ChatsUiState(
        circles = visibleRooms(),
        contacts = api.localStore.getCachedContacts().filter { it.status == "accepted" }
    ))
    val uiState: StateFlow<ChatsUiState> = _uiState.asStateFlow()

    init {
        loadLocalAndRefresh()
        viewModelScope.launch {
            api.localStore.changes.debounce(35).collect {
                loadLocalAndRefresh()
            }
        }
    }

    fun loadLocalAndRefresh() {
        val generation = localSnapshotGeneration.incrementAndGet()
        // Deleting a direct chat is device-local. The server may return the same
        // direct entity when the user opens that contact again. Once SQLite has
        // an unhidden direct row again, that is an explicit recreation and must
        // clear this ViewModel's old list tombstone too (otherwise it stays
        // missing until the app process is restarted).
        visibleRooms()
        val excludedIds = deletedCircleIds.toSet()
        viewModelScope.launch {
            val snapshot = withContext(Dispatchers.IO) {
                val localCircles = api.localStore.getRooms(currentUserId).filter { it.id !in excludedIds }
                val cachedContacts = api.localStore.getCachedContacts().filter { it.status == "accepted" }
                val lastMsgMap = mutableMapOf<String, MessageItem>()
                val unreadMap = mutableMapOf<String, Boolean>()
                val peerMap = mutableMapOf<String, ContactUser>()

                localCircles.forEach { circle ->
                    val rawMessages = api.localStore.getMessages(circle.roomType(), circle.id)
                    val messages = rawMessages.map { msg ->
                        msg.copy(body = SyndicCrypt.decryptE2EE(msg.body, circle.id))
                    }
                    resolveDirectPeerUser(
                        circle = circle,
                        currentUserId = currentUserId,
                        contacts = cachedContacts,
                        messages = rawMessages
                    )?.let { peerMap[circle.id] = it }
                    messages.lastOrNull()?.let { lastMsgMap[circle.id] = it }
                    unreadMap[circle.id] = messages.any { it.senderId != currentUserId && it.readAt == null }
                }
                LocalChatsSnapshot(localCircles, cachedContacts, peerMap, lastMsgMap, unreadMap)
            }
            if (generation != localSnapshotGeneration.get()) return@launch
            _uiState.update {
                it.copy(
                    circles = snapshot.circles,
                    contacts = snapshot.contacts,
                    lastMessageMap = snapshot.lastMessageMap,
                    unreadMap = snapshot.unreadMap,
                    peerMap = snapshot.peerMap,
                    isLoading = false
                )
            }
        }
    }

    private data class LocalChatsSnapshot(
        val circles: List<CircleItem>,
        val contacts: List<ContactItem>,
        val peerMap: Map<String, ContactUser>,
        val lastMessageMap: Map<String, MessageItem>,
        val unreadMap: Map<String, Boolean>
    )

    fun refresh() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }

            val contactsResult = api.listContacts().getOrElse { emptyList() }
            val acceptedContacts = contactsResult.filter { it.status == "accepted" }

            val peerMap = mutableMapOf<String, ContactUser>()
            val lastMsgMap = mutableMapOf<String, MessageItem>()
            val unreadMap = mutableMapOf<String, Boolean>()

            api.listCircles().onSuccess { _ ->
                val updatedCircles = visibleRooms()
                updatedCircles.forEach { circle ->
                    val rawMessages = api.localStore.getMessages(circle.roomType(), circle.id)
                    resolveDirectPeerUser(
                        circle = circle,
                        currentUserId = currentUserId,
                        contacts = acceptedContacts,
                        messages = rawMessages
                    )?.let { peerMap[circle.id] = it }
                    val messages = rawMessages.map { msg -> msg.copy(body = SyndicCrypt.decryptE2EE(msg.body, circle.id)) }
                    messages.lastOrNull()?.let { lastMsgMap[circle.id] = it }
                    val hasUnread = messages.any { it.senderId != currentUserId && it.readAt == null }
                    unreadMap[circle.id] = hasUnread
                }

                _uiState.update {
                    it.copy(
                        circles = updatedCircles,
                        contacts = acceptedContacts,
                        peerMap = peerMap,
                        lastMessageMap = lastMsgMap,
                        unreadMap = unreadMap,
                        error = null,
                        isLoading = false
                    )
                }
            }.onFailure { err ->
                val fallbackCircles = visibleRooms()
                _uiState.update { it.copy(circles = fallbackCircles, error = err.message, isLoading = false) }
            }
        }
    }

    fun onSearchQueryChange(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun onFilterTabChange(tab: ChatFilter) {
        _uiState.update { it.copy(filterTab = tab) }
    }

    fun toggleShowCreate() {
        _uiState.update { it.copy(showCreate = !it.showCreate) }
    }

    fun toggleShowArchived() {
        _uiState.update { it.copy(showArchived = !it.showArchived) }
    }

    fun onNewCircleNameChange(name: String) {
        _uiState.update { it.copy(newCircleName = name) }
    }

    fun createCircle() {
        val name = _uiState.value.newCircleName.trim()
        if (name.isBlank()) return
        val localId = "local_circle_${java.util.UUID.randomUUID()}"
        val localCircle = CircleItem(localId, name, "group", currentUserId, 30, 1)
        api.localStore.upsertCircles(listOf(localCircle))
        api.localStore.enqueueOperation(
            "circle_create",
            org.json.JSONObject().put("name", name).put("local_id", localId),
            "circle_create_$localId"
        )
        _uiState.update { it.copy(newCircleName = "", showCreate = false, circles = api.localStore.getRooms(currentUserId)) }
    }

    fun togglePin(circleId: String) {
        val circle = _uiState.value.circles.find { it.id == circleId } ?: return
        if (!circle.kind.equals("group", ignoreCase = true)) return // pin hanya untuk circle (grup)
        api.localStore.setCirclePinned(circleId, !circle.isPinned)
        _uiState.update { it.copy(circles = visibleRooms()) }
    }

    fun toggleArchive(circleId: String) {
        val circle = _uiState.value.circles.find { it.id == circleId } ?: return
        if (!circle.kind.equals("group", ignoreCase = true)) return // arsip hanya untuk circle (grup)
        api.localStore.setCircleArchived(circleId, !circle.isArchived)
        _uiState.update { it.copy(circles = visibleRooms()) }
    }

    fun deleteCircle(circleId: String) {
        val circle = _uiState.value.circles.find { it.id == circleId }
        val roomType = circle?.roomType() ?: "circle"
        val peerId = circle
            ?.takeIf { it.kind.equals("direct", ignoreCase = true) }
            ?.let { _uiState.value.peerMap[circleId]?.id }
        val pendingPeerDeletes = api.beginDirectCircleDeletion(circleId, peerId, roomType)

        deletedCircleIds.add(circleId)
        _uiState.update {
            it.copy(
                circles = it.circles.filter { c -> c.id != circleId },
                peerMap = it.peerMap.minus(circleId),
                lastMessageMap = it.lastMessageMap.minus(circleId),
                unreadMap = it.unreadMap.minus(circleId)
            )
        }
        viewModelScope.launch {
            if (roomType == "direct") {
                api.deleteCircle(circleId, pendingPeerDeletes, roomType)
            } else {
                api.deleteCircle(circleId, pendingPeerDeletes, roomType)
            }
        }
    }

    private fun visibleRooms(): List<CircleItem> {
        val rooms = api.localStore.getRooms(currentUserId)
        val visibleDirectIds = rooms.asSequence()
            .filter { it.kind.equals("direct", ignoreCase = true) }
            .map { it.id }
            .toSet()
        deletedCircleIds.removeAll(visibleDirectIds)
        return rooms.filter { it.id !in deletedCircleIds }
    }
}

class ChatsViewModelFactory(
    private val api: SyndicApiClient,
    private val currentUserId: String
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        return ChatsViewModel(api, currentUserId) as T
    }
}
