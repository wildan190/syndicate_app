package com.jetamp.syndicate_app.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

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

class ChatsViewModel(
    private val api: SyndicApiClient,
    private val currentUserId: String
) : ViewModel() {

    private val deletedCircleIds = mutableSetOf<String>()

    private val _uiState = MutableStateFlow(ChatsUiState(
        circles = api.localStore.getCircles().filter { it.id !in deletedCircleIds }
    ))
    val uiState: StateFlow<ChatsUiState> = _uiState.asStateFlow()

    init {
        loadLocalAndRefresh()
    }

    fun loadLocalAndRefresh() {
        val localCircles = api.localStore.getCircles().filter { it.id !in deletedCircleIds }
        val lastMsgMap = mutableMapOf<String, MessageItem>()
        val unreadMap = mutableMapOf<String, Boolean>()
        val peerMap = mutableMapOf<String, ContactUser>()

        localCircles.forEach { circle ->
            circle.members.firstOrNull { it.id != currentUserId && it.displayName.isNotBlank() }?.let { peer ->
                if (peer.id != currentUserId) {
                    peerMap[circle.id] = peer
                }
            }
            val rawMessages = api.localStore.getMessages(circle.id)
            val messages = rawMessages.map { msg ->
                if (msg.body.startsWith("[E2EE:v1]")) {
                    msg.copy(body = SyndicCrypt.decryptE2EE(msg.body, circle.id))
                } else {
                    msg
                }
            }
            messages.lastOrNull()?.let { lastMsgMap[circle.id] = it }
            unreadMap[circle.id] = messages.any { it.senderId != currentUserId && it.readAt == null }
        }
        _uiState.update {
            it.copy(
                circles = localCircles,
                lastMessageMap = lastMsgMap,
                unreadMap = unreadMap,
                peerMap = peerMap,
                isLoading = false
            )
        }
    }

    fun refresh() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }

            val contactsResult = api.listContacts().getOrElse { emptyList() }
            val acceptedContacts = contactsResult.filter { it.status == "accepted" }

            val peerMap = mutableMapOf<String, ContactUser>()
            val lastMsgMap = mutableMapOf<String, MessageItem>()
            val unreadMap = mutableMapOf<String, Boolean>()

            api.listCircles().onSuccess { _ ->
                val updatedCircles = api.localStore.getCircles().filter { it.id !in deletedCircleIds }
                updatedCircles.forEach { circle ->
                    // Fast, reliable peer resolution for avatars and display names (strictly never current user)
                    val peerFromMembers = circle.members.firstOrNull { it.id != currentUserId && it.displayName.isNotBlank() }
                    val peer = peerFromMembers ?: acceptedContacts.firstOrNull { c ->
                        val p = if (c.requester.id == currentUserId) c.recipient else c.requester
                        p.id != currentUserId && (
                            circle.kind == "direct" && (
                                circle.name.equals(p.displayName, ignoreCase = true) ||
                                circle.name.contains(p.pin, ignoreCase = true)
                            )
                        )
                    }?.let { c ->
                        if (c.requester.id == currentUserId) c.recipient else c.requester
                    }

                    val safePeer = if (peer?.id == currentUserId) null else peer
                    if (safePeer != null) {
                        peerMap[circle.id] = safePeer
                    }

                    val rawMessages = api.localStore.getMessages(circle.id)
                    val messages = rawMessages.map { msg ->
                        if (msg.body.startsWith("[E2EE:v1]")) {
                            msg.copy(body = SyndicCrypt.decryptE2EE(msg.body, circle.id))
                        } else {
                            msg
                        }
                    }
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
                val fallbackCircles = api.localStore.getCircles().filter { it.id !in deletedCircleIds }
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

        viewModelScope.launch {
            api.createCircle(name)
                .onSuccess {
                    _uiState.update { it.copy(newCircleName = "", showCreate = false) }
                    refresh()
                }
                .onFailure { err ->
                    _uiState.update { it.copy(error = err.message) }
                }
        }
    }

    fun togglePin(circleId: String) {
        val circle = _uiState.value.circles.find { it.id == circleId } ?: return
        api.localStore.setCirclePinned(circleId, !circle.isPinned)
        _uiState.update { it.copy(circles = api.localStore.getCircles().filter { c -> c.id !in deletedCircleIds }) }
    }

    fun toggleArchive(circleId: String) {
        val circle = _uiState.value.circles.find { it.id == circleId } ?: return
        api.localStore.setCircleArchived(circleId, !circle.isArchived)
        _uiState.update { it.copy(circles = api.localStore.getCircles().filter { c -> c.id !in deletedCircleIds }) }
    }

    fun deleteCircle(circleId: String) {
        val circle = _uiState.value.circles.find { it.id == circleId }
        val peerId = circle
            ?.takeIf { it.kind == "direct" || it.memberCount <= 2 }
            ?.let { _uiState.value.peerMap[circleId]?.id }
        val pendingPeerDeletes = api.beginDirectCircleDeletion(circleId, peerId)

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
            api.deleteCircle(circleId, pendingPeerDeletes).onFailure { err ->
                deletedCircleIds.remove(circleId)
                refresh()
                _uiState.update { it.copy(error = "Gagal hapus circle: ${err.message}") }
            }
        }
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
