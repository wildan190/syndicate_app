package com.jetamp.syndicate_app.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.jetamp.syndicate_app.data.ContactItem
import com.jetamp.syndicate_app.data.ContactUser
import com.jetamp.syndicate_app.data.SyndicApiClient
import com.jetamp.syndicate_app.data.UserProfile
import com.jetamp.syndicate_app.data.acceptContact
import com.jetamp.syndicate_app.data.blockContact
import com.jetamp.syndicate_app.data.deleteContact
import com.jetamp.syndicate_app.data.listContacts
import com.jetamp.syndicate_app.data.lookupPin
import com.jetamp.syndicate_app.data.requestContact
import com.jetamp.syndicate_app.data.unblockContact
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONObject

data class ContactsUiState(
    val contacts: List<ContactItem> = emptyList(),
    val pinQuery: String = "",
    val lookupResult: UserProfile? = null,
    val statusMsg: String? = null,
    val isLoading: Boolean = false,
    val contactSearchQuery: String = ""
)

class ContactsViewModel(private val api: SyndicApiClient, private val currentUser: UserProfile) : ViewModel() {
    private val _uiState = MutableStateFlow(ContactsUiState(contacts = api.localStore.getCachedContacts()))
    val uiState: StateFlow<ContactsUiState> = _uiState.asStateFlow()

    init {
        refresh()
        viewModelScope.launch {
            api.localStore.changes.collect {
                _uiState.update { state -> state.copy(contacts = api.localStore.getCachedContacts()) }
            }
        }
    }

    fun refresh() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = it.contacts.isEmpty()) }
            api.listContacts()
                .onSuccess { contacts ->
                    _uiState.update { it.copy(contacts = contacts, isLoading = false, statusMsg = null) }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            contacts = api.localStore.getCachedContacts(),
                            isLoading = false,
                            statusMsg = if (api.localStore.getCachedContacts().isNotEmpty()) "Offline · menampilkan kontak tersimpan" else err.message
                        )
                    }
                }
        }
    }

    fun onPinQueryChange(query: String) {
        // Reset hasil lookup & pesan saat query berubah agar user bisa mencari PIN baru lagi.
        _uiState.update { it.copy(pinQuery = query.uppercase().take(8), lookupResult = null, statusMsg = null) }
    }

    fun onContactSearchChange(query: String) {
        _uiState.update { it.copy(contactSearchQuery = query) }
    }

    fun lookupPin() {
        val pin = _uiState.value.pinQuery
        if (pin.length != 8) return

        viewModelScope.launch {
            _uiState.update { it.copy(statusMsg = null) }
            api.lookupPin(pin)
                .onSuccess { profile ->
                    _uiState.update { it.copy(lookupResult = profile) }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(lookupResult = null, statusMsg = err.message) }
                }
        }
    }

    fun requestContact() {
        val pin = _uiState.value.pinQuery
        if (pin.length != 8) return
        val targetProfile = _uiState.value.lookupResult ?: return

        val target = ContactUser(targetProfile.id, targetProfile.pin, targetProfile.displayName, targetProfile.presence, targetProfile.avatarUrl, targetProfile.lastSeenAt)
        val requester = ContactUser(currentUser.id, currentUser.pin, currentUser.displayName, currentUser.presence, currentUser.avatarUrl, currentUser.lastSeenAt)
        val local = ContactItem("local_request_${target.id}", "pending", null, requester, target)
        val optimistic = (api.localStore.getCachedContacts().filterNot { it.requester.id == target.id || it.recipient.id == target.id } + local)
        api.localStore.cacheContacts(optimistic)
        api.localStore.enqueueOperation("contact_request", JSONObject().put("pin", pin), "contact_request_${target.id}")
        _uiState.update { it.copy(contacts = optimistic, statusMsg = "Permintaan tersimpan lokal · sinkronisasi berjalan", pinQuery = "", lookupResult = null) }
    }

    fun acceptContact(contactId: String) {
        updateCachedContact(contactId) { it.copy(status = "accepted", acceptedAt = java.time.Instant.now().toString()) }
        api.localStore.enqueueOperation("contact_accept", JSONObject().put("contact_id", contactId), "contact_accept_$contactId")
        _uiState.update { it.copy(statusMsg = "Kontak diperbarui lokal · sinkronisasi berjalan") }
    }

    fun deleteContact(contactId: String) {
        val contact = _uiState.value.contacts.firstOrNull { it.id == contactId }
        val peerId = contact?.let { if (it.requester.id == currentUser.id) it.recipient.id else it.requester.id }
        peerId?.let { id ->
            api.localStore.getRooms(currentUser.id)
                .filter { it.kind == "direct" && it.members.any { peer -> peer.id == id } }
                .forEach { room ->
                    api.localStore.deleteDirectLocal(room.id)
                    api.forgetDirectCircle(room.id)
                }
        }
        val remaining = _uiState.value.contacts.filterNot { it.id == contactId }
        api.localStore.cacheContacts(remaining)
        _uiState.update { it.copy(contacts = remaining) }
        api.localStore.enqueueOperation("contact_delete", JSONObject().put("contact_id", contactId), "contact_delete_$contactId")
        _uiState.update { it.copy(statusMsg = "Kontak dihapus lokal · sinkronisasi berjalan") }
    }

    fun blockContact(contactId: String) {
        updateCachedContact(contactId) { it.copy(status = "blocked", blockedById = currentUser.id) }
        api.localStore.enqueueOperation("contact_block", JSONObject().put("contact_id", contactId), "contact_block_$contactId")
        _uiState.update { it.copy(statusMsg = "Kontak diblokir lokal · sinkronisasi berjalan") }
    }

    fun unblockContact(contactId: String) {
        val blockedBy = _uiState.value.contacts.firstOrNull { it.id == contactId }?.blockedById
        if (blockedBy != currentUser.id) return
        updateCachedContact(contactId) { it.copy(status = "accepted", blockedById = null) }
        api.localStore.enqueueOperation("contact_unblock", JSONObject().put("contact_id", contactId), "contact_unblock_$contactId")
        _uiState.update { it.copy(statusMsg = "Perubahan kontak tersimpan lokal · sinkronisasi berjalan") }
    }

    private fun updateCachedContact(contactId: String, transform: (ContactItem) -> ContactItem) {
        val cached = api.localStore.getCachedContacts()
        val updated = cached.map { if (it.id == contactId) transform(it) else it }
            .ifEmpty { _uiState.value.contacts.map { if (it.id == contactId) transform(it) else it } }
        api.localStore.cacheContacts(updated)
        _uiState.update { it.copy(contacts = updated) }
    }
}

class ContactsViewModelFactory(private val api: SyndicApiClient, private val currentUser: UserProfile) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        return ContactsViewModel(api, currentUser) as T
    }
}
