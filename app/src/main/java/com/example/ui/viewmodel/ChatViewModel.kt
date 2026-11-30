package com.example.ui.viewmodel

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.crypto.E2eeCryptoManager
import com.example.crypto.EncryptedMediaHelper
import com.example.data.local.DeletionPolicy
import com.example.data.model.ChatThread
import com.example.data.model.DecryptedMessageUi
import com.example.data.model.EncryptedMessage
import com.example.data.model.MessageStatus
import com.example.data.model.MessageType
import com.example.data.model.UiState
import com.example.data.repository.ChatRepository
import com.google.firebase.firestore.FirebaseFirestoreException
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class ChatViewModel(
    private val currentUserId: String,
    private val myName: String,
    private val peerUid: String,
    private val peerName: String,
    private val peerPublicKey: String,
    private val readReceiptsEnabled: Boolean,
    private val deletionPolicy: DeletionPolicy,
    private val screenshotAlertDelete: Boolean,
    private val chatRepo: ChatRepository,
    private val cryptoManager: E2eeCryptoManager,
    private val mediaHelper: EncryptedMediaHelper
) : ViewModel() {

    val chatId: String = chatRepo.deterministicChatId(currentUserId, peerUid)

    private val _fiveSecRemaining = MutableStateFlow<Int?>(null)
    val fiveSecRemaining: StateFlow<Int?> = _fiveSecRemaining.asStateFlow()

    private val _captureWarning = MutableStateFlow<String?>(null)
    val captureWarning: StateFlow<String?> = _captureWarning.asStateFlow()

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    private val _isSending = MutableStateFlow(false)
    val isSending: StateFlow<Boolean> = _isSending.asStateFlow()

    private var countdownJob: Job? = null

    val chatState: StateFlow<ChatThread?> = chatRepo.observeChat(chatId)
        .catch { error ->
            val fe = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (fe == null && error is CancellationException) throw error
            emit(null)
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = null
        )

    val messagesState: StateFlow<UiState<List<DecryptedMessageUi>>> = combine(
        chatRepo.observeMessages(chatId, currentUserId),
        chatState
    ) { encryptedList, chat ->
        val activePeerPub = chat?.peerPublicKey(currentUserId)?.ifBlank { peerPublicKey } ?: peerPublicKey

        // Acknowledge delivered & read statuses for peer messages while actively viewing chat
        val toDeliver = encryptedList.filter {
            it.recipientId == currentUserId && it.status == MessageStatus.SENT.name
        }.map { it.id }

        val toRead = encryptedList.filter {
            it.recipientId == currentUserId && it.status != MessageStatus.READ.name
        }.map { it.id }

        if (toDeliver.isNotEmpty() && !readReceiptsEnabled) {
            viewModelScope.launch { chatRepo.acknowledgeMessagesDelivered(chatId, toDeliver) }
        } else if (toRead.isNotEmpty() && readReceiptsEnabled) {
            viewModelScope.launch { chatRepo.markConversationRead(chatId, toRead, true) }
        }

        val decryptedList = encryptedList.map { msg -> decryptSingleMessage(msg, activePeerPub) }
        UiState.Success(decryptedList) as UiState<List<DecryptedMessageUi>>
    }
        .catch { error ->
            val fe = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (fe == null && error is CancellationException) throw error
            val root = fe ?: error
            emit(UiState.Error(root.message ?: "Failed to observe messages"))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = UiState.Loading
        )

    private fun decryptSingleMessage(msg: EncryptedMessage, peerPub: String): DecryptedMessageUi {
        val type = MessageType.fromString(msg.messageType)
        val text = if (msg.deletedForAll) {
            "Message deleted"
        } else if (type == MessageType.TEXT) {
            cryptoManager.decryptText(msg.ciphertextBase64, msg.nonceBase64, peerPub, chatId)
                .getOrElse { "[Unable to decrypt with current device key]" }
        } else {
            msg.mediaFileName ?: type.name
        }

        return DecryptedMessageUi(
            id = msg.id,
            chatId = msg.chatId,
            senderId = msg.senderId,
            recipientId = msg.recipientId,
            isMine = msg.senderId == currentUserId,
            messageType = type,
            textContent = text,
            mediaMimeType = msg.mediaMimeType,
            mediaFileName = msg.mediaFileName,
            mediaSizeBytes = msg.mediaSizeBytes,
            ciphertextBase64 = msg.ciphertextBase64,
            nonceBase64 = msg.nonceBase64,
            status = MessageStatus.fromString(msg.status),
            greetingFiveSecRule = msg.greetingFiveSecRule,
            expiresAtEpochMs = msg.expiresAtEpochMs,
            deletedForAll = msg.deletedForAll,
            createdAt = msg.createdAt
        )
    }

    fun sendMessage(text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        viewModelScope.launch {
            _isSending.value = true
            val res = chatRepo.sendEncryptedTextMessage(
                myName = myName,
                peerUid = peerUid,
                peerName = peerName,
                peerPublicKeyBase64 = peerPublicKey,
                plaintext = clean
            )
            _isSending.value = false
            res.onSuccess { created ->
                if (created.greetingFiveSecRule) {
                    startFiveSecondGreetingTimer(created.id)
                } else {
                    countdownJob?.cancel()
                    _fiveSecRemaining.value = null
                }
            }.onFailure {
                _statusBanner.value = it.localizedMessage ?: "Failed to send message"
            }
        }
    }

    fun sendMediaFromUri(uri: Uri, forcedType: String? = null) {
        viewModelScope.launch {
            _isSending.value = true
            val prepared = mediaHelper.prepareUriForEncryptedSend(
                uri = uri,
                forcedType = forcedType,
                peerPublicKeyBase64 = peerPublicKey,
                chatId = chatId
            )
            prepared.onSuccess { attachment ->
                val res = chatRepo.sendEncryptedMediaMessage(
                    myName = myName,
                    peerUid = peerUid,
                    peerName = peerName,
                    peerPublicKeyBase64 = peerPublicKey,
                    attachment = attachment
                )
                res.onFailure {
                    _statusBanner.value = it.localizedMessage ?: "Failed to send encrypted file"
                }
            }.onFailure {
                _statusBanner.value = it.localizedMessage ?: "Could not encrypt selected file"
            }
            _isSending.value = false
        }
    }

    fun sendCapturedCameraPhoto(file: File) {
        viewModelScope.launch {
            _isSending.value = true
            val prepared = mediaHelper.prepareFileForEncryptedSend(
                file = file,
                messageType = "IMAGE",
                mimeType = "image/jpeg",
                peerPublicKeyBase64 = peerPublicKey,
                chatId = chatId
            )
            prepared.onSuccess { attachment ->
                chatRepo.sendEncryptedMediaMessage(
                    myName = myName,
                    peerUid = peerUid,
                    peerName = peerName,
                    peerPublicKeyBase64 = peerPublicKey,
                    attachment = attachment
                ).onFailure {
                    _statusBanner.value = it.localizedMessage ?: "Failed to send photo"
                }
            }.onFailure {
                _statusBanner.value = it.localizedMessage ?: "Camera photo encryption failed"
            }
            file.delete()
            _isSending.value = false
        }
    }

    suspend fun decryptAttachmentToTempFile(msg: DecryptedMessageUi): Result<File> {
        val activePeerPub = chatState.value?.peerPublicKey(currentUserId)?.ifBlank { peerPublicKey } ?: peerPublicKey
        return mediaHelper.decryptMediaToEphemeralFile(
            chatId = chatId,
            messageId = msg.id,
            ciphertextBase64 = msg.ciphertextBase64,
            nonceBase64 = msg.nonceBase64,
            peerPublicKeyBase64 = activePeerPub,
            fileName = msg.mediaFileName ?: "attachment"
        )
    }

    private fun startFiveSecondGreetingTimer(firstMessageId: String) {
        countdownJob?.cancel()
        countdownJob = viewModelScope.launch {
            for (sec in 5 downTo 1) {
                _fiveSecRemaining.value = sec
                delay(1_000L)
                val currentChat = chatState.value
                if (currentChat != null && !currentChat.firstMessagePendingReply) {
                    _fiveSecRemaining.value = null
                    return@launch
                }
            }
            _fiveSecRemaining.value = null
            chatRepo.deleteExpiredFirstGreetingIfNoReply(chatId, firstMessageId)
            _statusBanner.value = "First 'Hi/Hello' deleted after 5s with no reply."
        }
    }

    fun onCaptureDetected(reason: String) {
        _captureWarning.value = reason
        if (screenshotAlertDelete) {
            viewModelScope.launch(NonCancellable) {
                chatRepo.wipeChatAndNotifyPeer(chatId, peerUid, "CAPTURE_DETECTED")
            }
        }
    }

    fun dismissWarnings() {
        _captureWarning.value = null
        _statusBanner.value = null
    }

    fun onLeaveChatScreen() {
        if (deletionPolicy == DeletionPolicy.ON_LEAVE_CHAT) {
            viewModelScope.launch(NonCancellable) {
                chatRepo.wipeChatAndNotifyPeer(chatId, peerUid, "CHAT_EXIT")
            }
        }
    }

    fun wipeChatNow() {
        viewModelScope.launch {
            chatRepo.wipeChatAndNotifyPeer(chatId, peerUid, "CHAT_EXIT")
            _statusBanner.value = "Conversation wiped on both devices."
        }
    }

    fun getSafetyFingerprint(): String {
        val myPub = cryptoManager.getPublicKeyBase64()
        return E2eeCryptoManager.computeSafetyFingerprint(myPub, peerPublicKey)
    }
}
