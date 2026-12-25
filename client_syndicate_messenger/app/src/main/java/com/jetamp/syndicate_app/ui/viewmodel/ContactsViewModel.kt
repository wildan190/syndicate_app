package com.jetamp.syndicate_app.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.jetamp.syndicate_app.data.ContactItem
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
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ContactsUiState(
    val contacts: List<ContactItem> = emptyList(),
    val pinQuery: String = "",
    val lookupResult: UserProfile? = null,
    val statusMsg: String? = null,
    val isLoading: Boolean = false,
    val contactSearchQuery: String = ""
)

class ContactsViewModel(private val api: SyndicApiClient) : ViewModel() {
    private val _uiState = MutableStateFlow(ContactsUiState())
    val uiState: StateFlow<ContactsUiState> = _uiState.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            api.listContacts()
                .onSuccess { contacts ->
                    _uiState.update { it.copy(contacts = contacts, isLoading = false, statusMsg = null) }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(isLoading = false, statusMsg = err.message) }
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

        viewModelScope.launch {
            api.requestContact(pin)
                .onSuccess {
                    _uiState.update { it.copy(statusMsg = "Permintaan terkirim ke $pin", pinQuery = "", lookupResult = null) }
                    refresh()
                }
                .onFailure { err ->
                    _uiState.update { it.copy(statusMsg = err.message) }
                }
        }
    }

    fun acceptContact(contactId: String) {
        viewModelScope.launch {
            api.acceptContact(contactId)
                .onSuccess { refresh() }
                .onFailure { err -> _uiState.update { it.copy(statusMsg = err.message) } }
        }
    }

    fun deleteContact(contactId: String) {
        viewModelScope.launch {
            api.deleteContact(contactId)
                .onSuccess { refresh() }
                .onFailure { err -> _uiState.update { it.copy(statusMsg = err.message) } }
        }
    }

    fun blockContact(contactId: String) {
        viewModelScope.launch {
            api.blockContact(contactId)
                .onSuccess {
                    _uiState.update { it.copy(statusMsg = "Kontak berhasil diblokir.") }
                    refresh()
                }
                .onFailure { err -> _uiState.update { it.copy(statusMsg = err.message) } }
        }
    }

    fun unblockContact(contactId: String) {
        viewModelScope.launch {
            api.unblockContact(contactId)
                .onSuccess {
                    _uiState.update { it.copy(statusMsg = "Blokir kontak berhasil dibuka.") }
                    refresh()
                }
                .onFailure { err -> _uiState.update { it.copy(statusMsg = err.message) } }
        }
    }
}

class ContactsViewModelFactory(private val api: SyndicApiClient) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        return ContactsViewModel(api) as T
    }
}
