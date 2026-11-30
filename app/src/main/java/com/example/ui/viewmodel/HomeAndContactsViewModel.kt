package com.example.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.crypto.E2eeCryptoManager
import com.example.data.model.CallSession
import com.example.data.model.CallStatus
import com.example.data.model.ChatThread
import com.example.data.model.DirectoryEntry
import com.example.data.model.MessageStatus
import com.example.data.model.SyncedContact
import com.example.data.model.UiState
import com.example.data.model.UserAccount
import com.example.data.repository.CallRepository
import com.example.data.repository.ChatRepository
import com.example.data.repository.ContactsRepository
import com.example.notifications.SathiNotificationHelper
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class ChatPreviewUi(
    val chat: ChatThread,
    val peerUid: String,
    val peerName: String,
    val peerPublicKey: String,
    val decryptedPreview: String,
    val isLastMine: Boolean,
    val lastStatus: MessageStatus
)

class HomeAndContactsViewModel(
    private val currentUserId: String,
    private val chatRepo: ChatRepository,
    private val contactsRepo: ContactsRepository,
    private val callRepo: CallRepository,
    private val cryptoManager: E2eeCryptoManager,
    private val notificationHelper: SathiNotificationHelper
) : ViewModel() {

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _contactSyncStatus = MutableStateFlow<String?>(null)
    val contactSyncStatus: StateFlow<String?> = _contactSyncStatus.asStateFlow()

    private val _isSyncing = MutableStateFlow(false)
    val isSyncing: StateFlow<Boolean> = _isSyncing.asStateFlow()

    private val _peerPresenceMap = MutableStateFlow<Map<String, DirectoryEntry>>(emptyMap())
    val peerPresenceMap: StateFlow<Map<String, DirectoryEntry>> = _peerPresenceMap.asStateFlow()

    private var activeAccount: UserAccount? = null
    private val observedPresenceHashes = mutableSetOf<String>()
    private val notifiedCallIds = mutableSetOf<String>()

    val chatsState: StateFlow<UiState<List<ChatPreviewUi>>> = chatRepo.observeChats(currentUserId)
        .map<List<ChatThread>, UiState<List<ChatPreviewUi>>> { threads ->
            val previews = threads
                .filter { it.lastMessageSenderId.isNotBlank() || it.lastMessageCiphertext.isNotBlank() }
                .map { chat ->
                val peerUid = chat.peerUid(currentUserId)
                val peerName = chat.peerName(currentUserId)
                val peerPub = chat.peerPublicKey(currentUserId)
                val decrypted = if (chat.lastMessageCiphertext.isNotBlank() && chat.lastMessageNonce.isNotBlank()) {
                    cryptoManager.decryptText(
                        chat.lastMessageCiphertext,
                        chat.lastMessageNonce,
                        peerPub,
                        chat.id
                    ).getOrElse { "Encrypted message" }
                } else {
                    "Encrypted message"
                }
                ChatPreviewUi(
                    chat = chat,
                    peerUid = peerUid,
                    peerName = peerName,
                    peerPublicKey = peerPub,
                    decryptedPreview = decrypted,
                    isLastMine = chat.lastMessageSenderId == currentUserId,
                    lastStatus = MessageStatus.fromString(chat.lastMessageStatus)
                )
            }
            UiState.Success(previews)
        }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val rootError = firestoreError ?: error
            emit(UiState.Error(rootError.message ?: "Failed to load conversations"))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = UiState.Loading
        )

    val contactsState: StateFlow<UiState<List<SyncedContact>>> = contactsRepo.observeSyncedContacts(currentUserId)
        .map<List<SyncedContact>, UiState<List<SyncedContact>>> { contacts ->
            contacts.forEach { contact -> watchPeerPresence(contact.phoneHash) }
            UiState.Success(contacts)
        }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val rootError = firestoreError ?: error
            emit(UiState.Error(rootError.message ?: "Failed to load contacts"))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = UiState.Loading
        )

    val incomingCalls: StateFlow<List<CallSession>> = callRepo.observeIncomingAndActiveCalls(currentUserId)
        .map { calls ->
            val ringing = calls.filter {
                it.calleeId == currentUserId && it.status == CallStatus.RINGING.name
            }
            for (call in ringing) {
                if (notifiedCallIds.add(call.id)) {
                    val acc = activeAccount
                    notificationHelper.showIncomingCallNotification(
                        callId = call.id,
                        callerName = call.callerName,
                        isVideo = call.callType == "VIDEO",
                        notificationsEnabled = acc?.notificationsEnabled ?: true
                    )
                }
            }
            calls
        }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            emit(emptyList())
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = emptyList()
        )

    fun bindAccount(account: UserAccount) {
        activeAccount = account
    }

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun clearSyncStatus() {
        _contactSyncStatus.value = null
    }

    fun syncPhoneContacts() {
        viewModelScope.launch {
            _isSyncing.value = true
            val res = contactsRepo.syncPhoneBookContacts()
            _isSyncing.value = false
            res.onSuccess { count ->
                _contactSyncStatus.value = if (count == 0) {
                    "No registered Sathi Chat users found in device contacts."
                } else {
                    "Synced $count registered Sathi Chat contact(s)."
                }
            }.onFailure {
                _contactSyncStatus.value = it.localizedMessage ?: "Contact sync failed"
            }
        }
    }

    fun addContactByPhoneNumber(rawPhone: String, onFound: (SyncedContact) -> Unit = {}) {
        viewModelScope.launch {
            _isSyncing.value = true
            val res = contactsRepo.findAndAddByPhoneNumber(rawPhone)
            _isSyncing.value = false
            res.onSuccess { contact ->
                if (contact == null) {
                    _contactSyncStatus.value = "No Sathi Chat account is registered with that phone number."
                } else {
                    _contactSyncStatus.value = "Added ${contact.displayName} to Sathi Contacts."
                    watchPeerPresence(contact.phoneHash)
                    onFound(contact)
                }
            }.onFailure {
                _contactSyncStatus.value = it.localizedMessage ?: "Lookup failed"
            }
        }
    }

    fun rejectIncomingCall(callId: String) {
        viewModelScope.launch {
            notificationHelper.cancelCallNotification(callId)
            callRepo.terminateCall(callId, CallStatus.REJECTED)
        }
    }

    private fun watchPeerPresence(phoneHash: String) {
        if (phoneHash.length != 64 || !observedPresenceHashes.add(phoneHash)) return
        viewModelScope.launch {
            contactsRepo.observePeerPresence(phoneHash)
                .catch { error ->
                    val fe = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (fe == null && error is CancellationException) throw error
                }
                .collect { entry ->
                    if (entry != null) {
                        _peerPresenceMap.value = _peerPresenceMap.value + (entry.userId to entry)
                    }
                }
        }
    }

    fun chatIdFor(peerUid: String): String = chatRepo.deterministicChatId(currentUserId, peerUid)
}
