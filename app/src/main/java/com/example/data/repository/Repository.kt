package com.example.data.repository

import com.example.crypto.E2eeCryptoManager
import com.example.crypto.EncryptedMediaHelper
import com.example.data.local.UserPreferencesRepository
import com.example.data.model.ChatThread
import com.example.data.model.EncryptedMessage
import com.example.data.model.MessageStatus
import com.example.data.model.UserAccount
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

/**
 * Unified Firestore CRUD repository for Sathi Chat's core domain models:
 * [UserAccount], [ChatThread], and [EncryptedMessage].
 *
 * All writes enforce zero-trust security rules (owner-isolated user documents,
 * SHA-256 directory keys, sorted participant lists, and client-side E2EE payloads).
 */
class Repository(
    private val db: FirebaseFirestore,
    private val cryptoManager: E2eeCryptoManager,
    private val mediaHelper: EncryptedMediaHelper,
    private val preferences: UserPreferencesRepository,
    private val auth: FirebaseAuth = Firebase.auth
) {
    private val authAndUserRepository = AuthAndUserRepository(db, cryptoManager, preferences, auth)
    private val chatRepository = ChatRepository(db, cryptoManager, mediaHelper, auth)

    private fun requireUserId(): String {
        return auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")
    }

    // -------------------------------------------------------------------------
    // USER PROFILE CRUD (users/{userId} & directory/{phoneHash})
    // -------------------------------------------------------------------------

    /**
     * Creates or updates the authenticated user's [UserAccount] in Firestore
     * and synchronizes their privacy-preserving SHA-256 phone lookup entry.
     */
    suspend fun saveUser(
        displayName: String,
        phoneNumber: String,
        email: String,
        devicePin: String = "",
        phoneVerified: Boolean = false,
        emailVerified: Boolean = false
    ): Result<UserAccount> {
        return authAndUserRepository.registerOrUpdateUserAccount(
            displayName = displayName,
            rawPhoneNumber = phoneNumber,
            email = email,
            devicePin = devicePin,
            phoneVerified = phoneVerified,
            emailVerified = emailVerified
        )
    }

    /**
     * Overload accepting a [UserAccount] model directly for Firestore persistence.
     */
    suspend fun saveUser(user: UserAccount, devicePin: String = ""): Result<UserAccount> {
        return authAndUserRepository.registerOrUpdateUserAccount(
            displayName = user.displayName,
            rawPhoneNumber = user.phoneNumber,
            email = user.email,
            devicePin = devicePin,
            phoneVerified = user.phoneVerified,
            emailVerified = user.emailVerified
        )
    }

    suspend fun getUser(userId: String): Result<UserAccount?> {
        return authAndUserRepository.getUserAccount(userId)
    }

    fun observeUser(userId: String): Flow<UserAccount?> {
        return authAndUserRepository.observeUserAccount(userId)
    }

    suspend fun deleteUser(userId: String): Result<Unit> {
        val path = "users/$userId"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Refusing cross-user deletion" }
            val userDoc = db.collection("users").document(uid)
            val snap = userDoc.get().await()
            val phone = snap.getString("phoneNumber").orEmpty()
            if (phone.isNotBlank()) {
                val normalized = E2eeCryptoManager.normalizePhoneE164(phone)
                if (normalized.length >= 5) {
                    val phoneHash = E2eeCryptoManager.sha256Hex(normalized)
                    val dirRef = db.collection("directory").document(phoneHash)
                    val dirSnap = dirRef.get().await()
                    if (dirSnap.exists() && dirSnap.getString("userId") == uid) {
                        dirRef.delete().await()
                    }
                }
            }
            if (snap.exists()) {
                userDoc.delete().await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    // -------------------------------------------------------------------------
    // CONVERSATION THREAD CRUD (chats/{chatId})
    // -------------------------------------------------------------------------

    /**
     * Initializes or fetches a two-party E2EE [ChatThread] in Firestore.
     *
     * If [initialPlaintext] is provided, the first encrypted message is created atomically
     * (including the 5-second "Hi"/"Hello" auto-delete rule). If omitted, the thread document
     * is initialized with empty encrypted preview fields while remaining hidden from the inbox
     * UI until the first message is sent or received.
     */
    suspend fun startConversation(
        myName: String,
        peerUid: String,
        peerName: String,
        peerPublicKeyBase64: String,
        initialPlaintext: String? = null
    ): Result<ChatThread> {
        val uid = auth.currentUser?.uid
            ?: return Result.failure(IllegalStateException("User must be signed in before starting a conversation."))
        require(peerUid.isNotBlank() && peerUid != uid) { "A distinct recipient UID is required." }

        val chatId = chatRepository.deterministicChatId(uid, peerUid)
        val path = "chats/$chatId"

        return try {
            if (!initialPlaintext.isNullOrBlank()) {
                chatRepository.sendEncryptedTextMessage(
                    myName = myName,
                    peerUid = peerUid,
                    peerName = peerName,
                    peerPublicKeyBase64 = peerPublicKeyBase64,
                    plaintext = initialPlaintext
                ).getOrThrow()
            } else {
                val chatRef = db.collection("chats").document(chatId)
                val existingSnap = chatRef.get().await()
                val myPublicKey = cryptoManager.getPublicKeyBase64()
                val uidA = if (uid < peerUid) uid else peerUid
                val uidB = if (uid < peerUid) peerUid else uid
                val uidAName = (if (uid < peerUid) myName else peerName).ifBlank { "Sathi User" }.take(80)
                val uidBName = (if (uid < peerUid) peerName else myName).ifBlank { "Sathi User" }.take(80)
                val uidAPub = if (uid < peerUid) myPublicKey else peerPublicKeyBase64
                val uidBPub = if (uid < peerUid) peerPublicKeyBase64 else myPublicKey

                if (!existingSnap.exists()) {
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
                ?: error("Conversation failed to load after startConversation")
            Result.success(saved)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun getConversation(chatId: String): Result<ChatThread?> {
        val path = "chats/$chatId"
        return try {
            requireUserId()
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

    fun observeConversations(userId: String): Flow<List<ChatThread>> {
        return chatRepository.observeChats(userId)
    }

    suspend fun deleteConversation(
        chatId: String,
        peerUid: String,
        reason: String = "CHAT_EXIT"
    ): Result<Unit> {
        return chatRepository.wipeChatAndNotifyPeer(chatId, peerUid, reason)
    }

    // -------------------------------------------------------------------------
    // E2EE MESSAGE CRUD (chats/{chatId}/messages/{messageId})
    // -------------------------------------------------------------------------

    /**
     * Encrypts [plaintext] client-side with ECDH + HKDF-SHA256 + AES-256-GCM before
     * storing the [EncryptedMessage] document in Firestore and updating [ChatThread] metadata.
     */
    suspend fun sendMessage(
        myName: String,
        peerUid: String,
        peerName: String,
        peerPublicKeyBase64: String,
        plaintext: String
    ): Result<EncryptedMessage> {
        return chatRepository.sendEncryptedTextMessage(
            myName = myName,
            peerUid = peerUid,
            peerName = peerName,
            peerPublicKeyBase64 = peerPublicKeyBase64,
            plaintext = plaintext
        )
    }

    fun observeMessages(chatId: String, userId: String): Flow<List<EncryptedMessage>> {
        return chatRepository.observeMessages(chatId, userId)
    }

    suspend fun getMessage(chatId: String, messageId: String): Result<EncryptedMessage?> {
        val path = "chats/$chatId/messages/$messageId"
        return try {
            requireUserId()
            val snap = db.collection("chats").document(chatId)
                .collection("messages").document(messageId)
                .get().await()
            val message = if (snap.exists()) {
                snap.toObject(EncryptedMessage::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            } else null
            Result.success(message)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, path)
            Result.failure(e)
        }
    }

    suspend fun updateMessageStatus(
        chatId: String,
        messageId: String,
        status: MessageStatus,
        readReceiptsEnabled: Boolean = true
    ): Result<Unit> {
        return when (status) {
            MessageStatus.DELIVERED -> chatRepository.acknowledgeMessagesDelivered(chatId, listOf(messageId))
            MessageStatus.READ -> chatRepository.markConversationRead(chatId, listOf(messageId), readReceiptsEnabled)
            MessageStatus.SENT -> Result.success(Unit)
        }
    }

    suspend fun deleteMessage(chatId: String, messageId: String): Result<Unit> {
        val path = "chats/$chatId/messages/$messageId"
        return try {
            requireUserId()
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

    fun observeConversationListForChat(chatId: String): Flow<ChatThread?> = flow {
        if (chatId.isBlank()) {
            emit(null)
            return@flow
        }
        val path = "chats/$chatId"
        emitAll(
            db.collection("chats").document(chatId)
                .snapshots()
                .map { snap ->
                    if (!snap.exists()) null
                    else snap.toObject(ChatThread::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                .catch { error ->
                    val fe = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (fe == null && error is CancellationException) throw error
                    val ex = fe ?: (error as? Exception)
                    if (ex != null && auth.currentUser != null) {
                        handleFirestoreError(ex, OperationType.GET, path)
                    }
                    throw error
                }
        )
    }

    fun deterministicChatId(uid1: String, uid2: String): String =
        chatRepository.deterministicChatId(uid1, uid2)
}
