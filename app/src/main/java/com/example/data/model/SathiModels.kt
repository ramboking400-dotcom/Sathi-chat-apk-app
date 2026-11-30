package com.example.data.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

enum class MessageStatus {
    SENT,
    DELIVERED,
    READ;

    companion object {
        fun fromString(raw: String?): MessageStatus =
            entries.firstOrNull { it.name == raw } ?: SENT
    }
}

enum class MessageType {
    TEXT,
    IMAGE,
    VIDEO,
    DOCUMENT;

    companion object {
        fun fromString(raw: String?): MessageType =
            entries.firstOrNull { it.name == raw } ?: TEXT
    }
}

enum class CallType {
    AUDIO,
    VIDEO;

    companion object {
        fun fromString(raw: String?): CallType =
            entries.firstOrNull { it.name == raw } ?: AUDIO
    }
}

enum class VideoQualityOption(
    val wireValue: String,
    val label: String,
    val width: Int,
    val height: Int,
    val fps: Int
) {
    UHD_4K("4K", "4K (2160p)", 3840, 2160, 30),
    HD_1000P("1000p", "1000p Custom", 1778, 1000, 30),
    HD_700P("700p", "700p", 1244, 700, 30);

    companion object {
        fun fromWire(raw: String?): VideoQualityOption =
            entries.firstOrNull { it.wireValue == raw } ?: HD_700P
    }
}

enum class CallStatus {
    RINGING,
    ACCEPTED,
    REJECTED,
    ENDED,
    MISSED;

    companion object {
        fun fromString(raw: String?): CallStatus =
            entries.firstOrNull { it.name == raw } ?: ENDED
    }
}

@Keep
@IgnoreExtraProperties
data class UserAccount(
    @DocumentId val id: String = "",
    val userId: String = "",
    val displayName: String = "",
    val phoneNumber: String = "",
    val phoneVerified: Boolean = false,
    val email: String = "",
    val emailVerified: Boolean = false,
    val activeDeviceId: String = "",
    val activeDeviceName: String = "",
    val deviceLockCodeHash: String = "",
    val publicKeyBase64: String = "",
    val readReceiptsEnabled: Boolean = true,
    val showLastSeen: Boolean = true,
    val deletionPolicy: String = "ON_LOGOUT",
    val screenshotAlertDelete: Boolean = true,
    val biometricLockEnabled: Boolean = false,
    val notificationsEnabled: Boolean = true,
    val notificationPreviewEnabled: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class DirectoryEntry(
    @DocumentId val id: String = "",
    val userId: String = "",
    val phoneHash: String = "",
    val displayName: String = "",
    val publicKeyBase64: String = "",
    val online: Boolean = false,
    @ServerTimestamp val lastSeen: Timestamp? = null,
    val showLastSeen: Boolean = true,
    val readReceiptsEnabled: Boolean = true,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class SyncedContact(
    @DocumentId val id: String = "",
    val contactUid: String = "",
    val displayName: String = "",
    val phoneHash: String = "",
    val phoneMasked: String = "",
    val publicKeyBase64: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class ChatThread(
    @DocumentId val id: String = "",
    val participantUids: List<String> = emptyList(),
    val uidA: String = "",
    val uidB: String = "",
    val uidAName: String = "",
    val uidBName: String = "",
    val uidAPublicKey: String = "",
    val uidBPublicKey: String = "",
    val lastMessageCiphertext: String = "",
    val lastMessageNonce: String = "",
    val lastMessageSenderId: String = "",
    val lastMessageStatus: String = "SENT",
    val lastMessagePreviewType: String = "TEXT",
    val firstMessagePendingReply: Boolean = false,
    val firstMessageId: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun peerUid(myUid: String): String = if (uidA == myUid) uidB else uidA
    fun peerName(myUid: String): String = if (uidA == myUid) uidBName else uidAName
    fun peerPublicKey(myUid: String): String = if (uidA == myUid) uidBPublicKey else uidAPublicKey
}

@Keep
@IgnoreExtraProperties
data class EncryptedMessage(
    @DocumentId val id: String = "",
    val chatId: String = "",
    val senderId: String = "",
    val recipientId: String = "",
    val participantUids: List<String> = emptyList(),
    val messageType: String = "TEXT",
    val ciphertextBase64: String = "",
    val nonceBase64: String = "",
    val mediaMimeType: String? = null,
    val mediaFileName: String? = null,
    val mediaSizeBytes: Long? = null,
    val status: String = "SENT",
    val greetingFiveSecRule: Boolean = false,
    val expiresAtEpochMs: Long? = null,
    val deletedForAll: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

data class DecryptedMessageUi(
    val id: String,
    val chatId: String,
    val senderId: String,
    val recipientId: String,
    val isMine: Boolean,
    val messageType: MessageType,
    val textContent: String,
    val mediaMimeType: String?,
    val mediaFileName: String?,
    val mediaSizeBytes: Long?,
    val ciphertextBase64: String,
    val nonceBase64: String,
    val status: MessageStatus,
    val greetingFiveSecRule: Boolean,
    val expiresAtEpochMs: Long?,
    val deletedForAll: Boolean,
    val createdAt: Timestamp?
)

@Keep
@IgnoreExtraProperties
data class DeletionTombstone(
    @DocumentId val id: String = "",
    val senderId: String = "",
    val targetUid: String = "",
    val participantUids: List<String> = emptyList(),
    val chatId: String = "",
    val reason: String = "LOGOUT",
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class CallSession(
    @DocumentId val id: String = "",
    val callerId: String = "",
    val calleeId: String = "",
    val callerName: String = "",
    val calleeName: String = "",
    val participantUids: List<String> = emptyList(),
    val callType: String = "AUDIO",
    val requestedQuality: String = "700p",
    val status: String = "RINGING",
    val offerSdp: String = "",
    val answerSdp: String = "",
    val qualityWarning: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class IceCandidateRecord(
    @DocumentId val id: String = "",
    val callId: String = "",
    val senderId: String = "",
    val participantUids: List<String> = emptyList(),
    val sdpMid: String = "",
    val sdpMLineIndex: Int = 0,
    val candidate: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null
)

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}
