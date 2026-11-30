package com.example.repository

import com.example.crypto.E2eeCryptoManager
import com.example.crypto.EncryptedMediaHelper
import com.example.data.local.UserPreferencesRepository
import com.example.data.model.ChatThread
import com.example.data.model.EncryptedMessage
import com.example.data.model.MessageStatus
import com.example.data.model.UserAccount
import com.example.data.repository.AuthAndUserRepository
import com.example.data.repository.OperationType
import com.example.data.repository.handleFirestoreError
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import com.example.data.repository.ChatRepository as DataChatRepository

/**
 * Core Firestore CRUD repository in [com.example.repository] covering:
 * 1. Saving, reading, observing, and deleting user profiles (`users/{userId}` + `directory/{phoneHash}`).
 * 2. Initializing, querying, updating, and wiping E2EE conversation threads (`chats/{chatId}`).
 * 3. Structured E2EE message persistence (`chats/{chatId}/messages/{messageId}`).
 */
class ChatRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth,
    private val cryptoManager: E2eeCryptoManager,
    private val mediaHelper: EncryptedMediaHelper,
    private val preferences: UserPreferencesRepository
) {
    private val authUserDelegate = AuthAndUserRepository(db, cryptoManager, preferences, auth)
    private val chatDelegate = DataChatRepository(db, cryptoManager, mediaHelper, auth)

    private fun requireUid(): String {
        return auth.currentUser?.uid
            ?: throw IllegalStateException("Authenticated Firebase user is required for Firestore operations.")
    }

    fun deterministicChatId(uid1: String, uid2: String): String =
        chatDelegate.deterministicChatId(uid1, uid2)

    // =========================================================================
    // 1. USER PROFILE CRUD (users/{userId} & directory/{phoneHash})
    // =========================================================================

    suspend fun saveUserProfile(
        displayName: String,
        phoneNumber: String,
        email: String,
        devicePin: String = "",
        phoneVerified: Boolean = false,
        emailVerified: Boolean = false
    ): Result<UserAccount> {
        return authUserDelegate.registerOrUpdateUserAccount(
            displayName = displayName,
            rawPhoneNumber = phoneNumber,
            email = email,
            devicePin = devicePin,
            phoneVerified = phoneVerified,
            emailVerified = emailVerified
        )
    }

    suspend fun saveUserProfile(profile: UserAccount, devicePin: String = ""): Result<UserAccount> {
        return authUserDelegate.registerOrUpdateUserAccount(
            displayName = profile.displayName,
            rawPhoneNumber = profile.phoneNumber,
            email = profile.email,
            devicePin = devicePin,
            phoneVerified = profile.phoneVerified,
            emailVerified = profile.emailVerified
        )
    }

    suspend fun getUserProfile(userId: String): Result<UserAccount?> {
        return authUserDelegate.getUserAccount(userId)
    }

    fun observeUserProfile(userId: String): Flow<UserAccount?> {
        return authUserDelegate.observeUserAccount(userId)
    }

    suspend fun deleteUserProfile(userId: String): Result<Unit> {
        val path = "users/$userId"
        return try {
            val uid = requireUid()
            check(uid == userId) { "Cannot delete another user's profile." }
            val userRef = db.collection("users").document(uid)
            val snap = userRef.get().await()
            val phone = snap.getString("phoneNumber").orEmpty()
            if (phone.isNotBlank()) {
                val e164 = E2eeCryptoManager.normalizePhoneE164(phone)
                if (e164.length >= 5) {
                    val phoneHash = E2eeCryptoManager.sha256Hex(e164)
                    val dirRef = db.collection("directory").document(phoneHash)
                    val dirSnap = dirRef.get().await()
                    if (dirSnap.exists() && dirSnap.getString("userId") == uid) {
                        dirRef.delete().await()
                    }
                }
            }
            if (snap.exists()) {
                userRef.delete().await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    // =========================================================================
    // 2. CONVERSATION THREAD CRUD (chats/{chatId})
    // =========================================================================

    /**
     * Initializes (or retrieves & refreshes) a two-participant [ChatThread] in Firestore.
     * Orders participant IDs lexicographically to match `firestore.rules` invariants.
     */
    suspend fun initializeConversationThread(
        myName: String,
        peerUid: String,
        peerName: String,
        peerPublicKeyBase64: String,
        initialPlaintext: String? = null
    ): Result<ChatThread> {
        val uid = auth.currentUser?.uid
            ?: return Result.failure(IllegalStateException("Authenticated Firebase user required."))
        require(peerUid.isNotBlank() && peerUid != uid) { "Peer UID must be non-empty and distinct." }

        val chatId = deterministicChatId(uid, peerUid)
        val path = "chats/$chatId"

        return try {
            if (!initialPlaintext.isNullOrBlank()) {
                chatDelegate.sendEncryptedTextMessage(
                    myName = myName,
                    peerUid = peerUid,
                    peerName = peerName,
                    peerPublicKeyBase64 = peerPublicKeyBase64,
                    plaintext = initialPlaintext
                ).getOrThrow()
            } else {
                val chatRef = db.collection("chats").document(chatId)
                val existing = chatRef.get().await()
                val myPublicKey = cryptoManager.getPublicKeyBase64()
                val uidA = if (uid < peerUid) uid else peerUid
                val uidB = if (uid < peerUid) peerUid else uid
                val uidAName = (if (uid < peerUid) myName else peerName).ifBlank { "Sathi User" }.take(80)
                val uidBName = (if (uid < peerUid) peerName else myName).ifBlank { "Sathi User" }.take(80)
                val uidAPub = if (uid < peerUid) myPublicKey else peerPublicKeyBase64
                val uidBPub = if (uid < peerUid) peerPublicKeyBase64 else myPublicKey

                if (!existing.exists()) {
                    chatRef.set(
                        mapOf(
                            "participantUids" to listOf(uidA, uidB),
                            "uidA" to uidA,
                            "uidB" to uidB,
                            "uidAName" to uidAName,
                            "uidBName" to uidBName,
                            "uidAPublicKey" to uidAPub,
                            "uidBPublicKey" to uidBPub,
                            "lastMessageCiphertext" to "",
                            "lastMessageNonce" to "",
                            "lastMessageSenderId" to "",
                            "lastMessageStatus" to "SENT",
                            "lastMessagePreviewType" to "TEXT",
                            "firstMessagePendingReply" to false,
                            "firstMessageId" to "",
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                } else {
                    chatRef.update(
                        mapOf(
                            "uidAName" to uidAName,
                            "uidBName" to uidBName,
                            "uidAPublicKey" to uidAPub,
                            "uidBPublicKey" to uidBPub,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                }
            }

            val saved = db.collection("chats").document(chatId).get().await()
                .toObject(ChatThread::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                ?: error("Chat thread missing after initialization")
            Result.success(saved)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun getConversationThread(chatId: String): Result<ChatThread?> {
        val path = "chats/$chatId"
        return try {
            requireUid()
            val snap = db.collection("chats").document(chatId).get().await()
            val thread = if (snap.exists()) {
                snap.toObject(ChatThread::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            } else null
            Result.success(thread)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, path)
            Result.failure(e)
        }
    }

    fun observeConversationThreads(userId: String): Flow<List<ChatThread>> =
        chatDelegate.observeChats(userId)

    suspend fun deleteConversationThread(
        chatId: String,
        peerUid: String,
        reason: String = "CHAT_EXIT"
    ): Result<Unit> = chatDelegate.wipeChatAndNotifyPeer(chatId, peerUid, reason)

    // =========================================================================
    // 3. STRUCTURED E2EE MESSAGE PERSISTENCE (chats/{chatId}/messages/{messageId})
    // =========================================================================

    /**
     * Encrypts [plaintext] before transmission using ECDH + HKDF-SHA256 + AES-256-GCM
     * and persists a structured [EncryptedMessage] document alongside [ChatThread] preview metadata.
     */
    suspend fun persistTextMessage(
        myName: String,
        peerUid: String,
        peerName: String,
        peerPublicKeyBase64: String,
        plaintext: String
    ): Result<EncryptedMessage> {
        return chatDelegate.sendEncryptedTextMessage(
            myName = myName,
            peerUid = peerUid,
            peerName = peerName,
            peerPublicKeyBase64 = peerPublicKeyBase64,
            plaintext = plaintext
        )
    }

    /**
     * Persists an already-encrypted [EncryptedMessage] payload directly with strict
     * schema validation and server timestamps.
     */
    suspend fun persistStructuredMessage(message: EncryptedMessage): Result<EncryptedMessage> {
        val uid = auth.currentUser?.uid
            ?: return Result.failure(IllegalStateException("Authenticated Firebase user required."))
        require(message.senderId == uid) { "Sender UID must match authenticated user." }
        val chatId = message.chatId.ifBlank { deterministicChatId(uid, message.recipientId) }
        val msgId = message.id.ifBlank { "msg_${UUID.randomUUID().toString().replace("-", "").take(20)}" }
        val path = "chats/$chatId/messages/$msgId"

        return try {
            val uidA = if (uid < message.recipientId) uid else message.recipientId
            val uidB = if (uid < message.recipientId) message.recipientId else uid
            val payload = mutableMapOf<String, Any>(
                "chatId" to chatId,
                "senderId" to uid,
                "recipientId" to message.recipientId,
                "participantUids" to listOf(uidA, uidB),
                "messageType" to message.messageType,
                "ciphertextBase64" to message.ciphertextBase64,
                "nonceBase64" to message.nonceBase64,
                "status" to message.status,
                "greetingFiveSecRule" to message.greetingFiveSecRule,
                "deletedForAll" to message.deletedForAll,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            message.mediaMimeType?.let { payload["mediaMimeType"] = it.take(120) }
            message.mediaFileName?.let { payload["mediaFileName"] = it.take(180) }
            message.mediaSizeBytes?.let { payload["mediaSizeBytes"] = it }
            message.expiresAtEpochMs?.let { payload["expiresAtEpochMs"] = it }

            val ref = db.collection("chats").document(chatId)
                .collection("messages").document(msgId)
            ref.set(payload).await()

            val stored = ref.get().await()
                .toObject(EncryptedMessage::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                ?: message.copy(id = msgId, chatId = chatId, participantUids = listOf(uidA, uidB))
            Result.success(stored)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun getMessage(chatId: String, messageId: String): Result<EncryptedMessage?> {
        val path = "chats/$chatId/messages/$messageId"
        return try {
            requireUid()
            val snap = db.collection("chats").document(chatId)
                .collection("messages").document(messageId)
                .get().await()
            val msg = if (snap.exists()) {
                snap.toObject(EncryptedMessage::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            } else null
            Result.success(msg)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, path)
            Result.failure(e)
        }
    }

    fun observeMessages(chatId: String, userId: String): Flow<List<EncryptedMessage>> = flow {
        if (chatId.isBlank() || userId.isBlank()) {
            emit(emptyList())
            return@flow
        }
        val path = "chats/$chatId/messages"
        emitAll(
            db.collection("chats").document(chatId).collection("messages")
                .whereArrayContains("participantUids", userId)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        EncryptedMessage::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedBy { it.createdAt ?: Timestamp(0, 0) }
                }
                .catch { error ->
                    val fe = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (fe == null && error is CancellationException) throw error
                    val ex = fe ?: (error as? Exception)
                    if (ex != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(ex, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun updateMessageStatus(
        chatId: String,
        messageId: String,
        status: MessageStatus,
        readReceiptsEnabled: Boolean = true
    ): Result<Unit> {
        return when (status) {
            MessageStatus.DELIVERED -> chatDelegate.acknowledgeMessagesDelivered(chatId, listOf(messageId))
            MessageStatus.READ -> chatDelegate.markConversationRead(chatId, listOf(messageId), readReceiptsEnabled)
            MessageStatus.SENT -> Result.success(Unit)
        }
    }

    suspend fun deleteMessage(chatId: String, messageId: String): Result<Unit> {
        val path = "chats/$chatId/messages/$messageId"
        return try {
            requireUid()
            db.collection("chats").document(chatId)
                .collection("messages").document(messageId)
                .delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }
}
