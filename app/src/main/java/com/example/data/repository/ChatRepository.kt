package com.example.data.repository

import com.example.crypto.E2eeCryptoManager
import com.example.crypto.EncryptedMediaHelper
import com.example.crypto.PreparedMediaAttachment
import com.example.data.model.ChatThread
import com.example.data.model.DeletionTombstone
import com.example.data.model.EncryptedMessage
import com.example.data.model.MessageStatus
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

class ChatRepository(
    private val db: FirebaseFirestore,
    private val cryptoManager: E2eeCryptoManager,
    private val mediaHelper: EncryptedMediaHelper,
    private val auth: FirebaseAuth = Firebase.auth
) {

    private fun requireUserId(): String {
        return auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before messaging.")
    }

    fun deterministicChatId(uid1: String, uid2: String): String {
        return if (uid1 < uid2) "${uid1}_${uid2}" else "${uid2}_${uid1}"
    }

    fun observeChats(userId: String): Flow<List<ChatThread>> = flow {
        if (userId.isBlank()) {
            emit(emptyList())
            return@flow
        }
        val path = "chats"
        emitAll(
            db.collection("chats")
                .whereArrayContains("participantUids", userId)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        ChatThread::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.updatedAt ?: it.createdAt ?: Timestamp(0, 0) }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeChat(chatId: String): Flow<ChatThread?> = flow {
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
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser != null) {
                        handleFirestoreError(exceptionToLog, OperationType.GET, path)
                    }
                    throw error
                }
        )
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
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeDeletionTombstones(userId: String): Flow<List<DeletionTombstone>> = flow {
        if (userId.isBlank()) {
            emit(emptyList())
            return@flow
        }
        val path = "deletion_tombstones"
        emitAll(
            db.collection("deletion_tombstones")
                .whereArrayContains("participantUids", userId)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        DeletionTombstone::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    /**
     * Sends an E2EE text message. Creates the conversation thread ONLY on the first message.
     * Enforces the 5-second Hi/Hello first-message rule when starting a new conversation.
     */
    suspend fun sendEncryptedTextMessage(
        myName: String,
        peerUid: String,
        peerName: String,
        peerPublicKeyBase64: String,
        plaintext: String
    ): Result<EncryptedMessage> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        val chatId = deterministicChatId(uid, peerUid)
        val msgId = "msg_${UUID.randomUUID().toString().replace("-", "").take(20)}"
        val path = "chats/$chatId/messages/$msgId"

        return try {
            val cleanText = plaintext.trim()
            require(cleanText.isNotEmpty()) { "Message cannot be empty" }
            val myPublicKey = cryptoManager.getPublicKeyBase64()
            val encrypted = cryptoManager.encryptText(cleanText, peerPublicKeyBase64, chatId)

            val chatRef = db.collection("chats").document(chatId)
            val chatSnap = chatRef.get().await()
            val existingMessages = if (chatSnap.exists()) {
                chatRef.collection("messages")
                    .whereArrayContains("participantUids", uid)
                    .get().await().size()
            } else 0

            val isFirstGreetingHiOrHello = !chatSnap.exists() && existingMessages == 0 &&
                (cleanText.equals("hi", ignoreCase = true) || cleanText.equals("hello", ignoreCase = true))

            val expiresAt = if (isFirstGreetingHiOrHello) System.currentTimeMillis() + 5_000L else null

            val uidA = if (uid < peerUid) uid else peerUid
            val uidB = if (uid < peerUid) peerUid else uid
            val uidAName = if (uid < peerUid) myName else peerName
            val uidBName = if (uid < peerUid) peerName else myName
            val uidAPub = if (uid < peerUid) myPublicKey else peerPublicKeyBase64
            val uidBPub = if (uid < peerUid) peerPublicKeyBase64 else myPublicKey

            val existingChat = chatSnap.toObject(ChatThread::class.java)
            val wasPendingGreetingReply = existingChat?.firstMessagePendingReply == true &&
                existingChat.lastMessageSenderId != uid

            if (!chatSnap.exists()) {
                chatRef.set(
                    mapOf(
                        "participantUids" to listOf(uidA, uidB),
                        "uidA" to uidA,
                        "uidB" to uidB,
                        "uidAName" to uidAName.take(80),
                        "uidBName" to uidBName.take(80),
                        "uidAPublicKey" to uidAPub,
                        "uidBPublicKey" to uidBPub,
                        "lastMessageCiphertext" to encrypted.ciphertextBase64.take(4096),
                        "lastMessageNonce" to encrypted.nonceBase64,
                        "lastMessageSenderId" to uid,
                        "lastMessageStatus" to "SENT",
                        "lastMessagePreviewType" to "TEXT",
                        "firstMessagePendingReply" to isFirstGreetingHiOrHello,
                        "firstMessageId" to if (isFirstGreetingHiOrHello) msgId else "",
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                chatRef.update(
                    mapOf(
                        "uidAName" to uidAName.take(80),
                        "uidBName" to uidBName.take(80),
                        "uidAPublicKey" to uidAPub,
                        "uidBPublicKey" to uidBPub,
                        "lastMessageCiphertext" to encrypted.ciphertextBase64.take(4096),
                        "lastMessageNonce" to encrypted.nonceBase64,
                        "lastMessageSenderId" to uid,
                        "lastMessageStatus" to "SENT",
                        "lastMessagePreviewType" to "TEXT",
                        "firstMessagePendingReply" to if (wasPendingGreetingReply) false else (existingChat?.firstMessagePendingReply ?: false),
                        "firstMessageId" to if (wasPendingGreetingReply) "" else (existingChat?.firstMessageId ?: ""),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }

            val msgMap = mutableMapOf<String, Any>(
                "chatId" to chatId,
                "senderId" to uid,
                "recipientId" to peerUid,
                "participantUids" to listOf(uidA, uidB),
                "messageType" to "TEXT",
                "ciphertextBase64" to encrypted.ciphertextBase64,
                "nonceBase64" to encrypted.nonceBase64,
                "status" to "SENT",
                "greetingFiveSecRule" to isFirstGreetingHiOrHello,
                "deletedForAll" to false,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (expiresAt != null) {
                msgMap["expiresAtEpochMs"] = expiresAt
            }

            val msgRef = chatRef.collection("messages").document(msgId)
            msgRef.set(msgMap).await()

            val created = msgRef.get().await()
                .toObject(EncryptedMessage::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                ?: EncryptedMessage(
                    id = msgId,
                    chatId = chatId,
                    senderId = uid,
                    recipientId = peerUid,
                    participantUids = listOf(uidA, uidB),
                    messageType = "TEXT",
                    ciphertextBase64 = encrypted.ciphertextBase64,
                    nonceBase64 = encrypted.nonceBase64,
                    status = "SENT",
                    greetingFiveSecRule = isFirstGreetingHiOrHello,
                    expiresAtEpochMs = expiresAt
                )
            Result.success(created)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun sendEncryptedMediaMessage(
        myName: String,
        peerUid: String,
        peerName: String,
        peerPublicKeyBase64: String,
        attachment: PreparedMediaAttachment
    ): Result<EncryptedMessage> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        val chatId = deterministicChatId(uid, peerUid)
        val msgId = "msg_${UUID.randomUUID().toString().replace("-", "").take(20)}"
        val path = "chats/$chatId/messages/$msgId"

        return try {
            val myPublicKey = cryptoManager.getPublicKeyBase64()
            val previewEncrypted = cryptoManager.encryptText(
                "[${attachment.messageType}] ${attachment.fileName}",
                peerPublicKeyBase64,
                chatId
            )

            val uidA = if (uid < peerUid) uid else peerUid
            val uidB = if (uid < peerUid) peerUid else uid
            val uidAName = if (uid < peerUid) myName else peerName
            val uidBName = if (uid < peerUid) peerName else myName
            val uidAPub = if (uid < peerUid) myPublicKey else peerPublicKeyBase64
            val uidBPub = if (uid < peerUid) peerPublicKeyBase64 else myPublicKey

            val chatRef = db.collection("chats").document(chatId)
            val chatSnap = chatRef.get().await()
            if (!chatSnap.exists()) {
                chatRef.set(
                    mapOf(
                        "participantUids" to listOf(uidA, uidB),
                        "uidA" to uidA,
                        "uidB" to uidB,
                        "uidAName" to uidAName.take(80),
                        "uidBName" to uidBName.take(80),
                        "uidAPublicKey" to uidAPub,
                        "uidBPublicKey" to uidBPub,
                        "lastMessageCiphertext" to previewEncrypted.ciphertextBase64.take(4096),
                        "lastMessageNonce" to previewEncrypted.nonceBase64,
                        "lastMessageSenderId" to uid,
                        "lastMessageStatus" to "SENT",
                        "lastMessagePreviewType" to attachment.messageType,
                        "firstMessagePendingReply" to false,
                        "firstMessageId" to "",
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                chatRef.update(
                    mapOf(
                        "uidAName" to uidAName.take(80),
                        "uidBName" to uidBName.take(80),
                        "uidAPublicKey" to uidAPub,
                        "uidBPublicKey" to uidBPub,
                        "lastMessageCiphertext" to previewEncrypted.ciphertextBase64.take(4096),
                        "lastMessageNonce" to previewEncrypted.nonceBase64,
                        "lastMessageSenderId" to uid,
                        "lastMessageStatus" to "SENT",
                        "lastMessagePreviewType" to attachment.messageType,
                        "firstMessagePendingReply" to false,
                        "firstMessageId" to "",
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }

            val msgRef = chatRef.collection("messages").document(msgId)
            msgRef.set(
                mapOf(
                    "chatId" to chatId,
                    "senderId" to uid,
                    "recipientId" to peerUid,
                    "participantUids" to listOf(uidA, uidB),
                    "messageType" to attachment.messageType,
                    "ciphertextBase64" to attachment.encryptedPayload.ciphertextBase64,
                    "nonceBase64" to attachment.encryptedPayload.nonceBase64,
                    "mediaMimeType" to attachment.mimeType.take(120),
                    "mediaFileName" to attachment.fileName.take(180),
                    "mediaSizeBytes" to attachment.sizeBytes,
                    "status" to "SENT",
                    "greetingFiveSecRule" to false,
                    "deletedForAll" to false,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()

            val created = msgRef.get().await()
                .toObject(EncryptedMessage::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                ?: EncryptedMessage(id = msgId, chatId = chatId, senderId = uid, recipientId = peerUid)
            Result.success(created)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    /**
     * Marks incoming SENT messages as DELIVERED as soon as recipient's device receives them.
     */
    suspend fun acknowledgeMessagesDelivered(chatId: String, messageIds: List<String>): Result<Unit> {
        if (messageIds.isEmpty()) return Result.success(Unit)
        return try {
            val uid = requireUserId()
            for (msgId in messageIds) {
                val ref = db.collection("chats").document(chatId).collection("messages").document(msgId)
                ref.update(
                    mapOf(
                        "status" to MessageStatus.DELIVERED.name,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            val chatSnap = db.collection("chats").document(chatId).get().await()
            if (chatSnap.exists() && chatSnap.getString("lastMessageSenderId") != uid &&
                chatSnap.getString("lastMessageStatus") == MessageStatus.SENT.name
            ) {
                db.collection("chats").document(chatId).update(
                    mapOf(
                        "lastMessageStatus" to MessageStatus.DELIVERED.name,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "chats/$chatId/messages")
            Result.failure(e)
        }
    }

    /**
     * Marks messages READ ONLY when recipient actually opens & views the chat
     * AND only if recipient's Read Receipts setting is enabled.
     */
    suspend fun markConversationRead(
        chatId: String,
        messageIds: List<String>,
        readReceiptsEnabled: Boolean
    ): Result<Unit> {
        if (!readReceiptsEnabled || messageIds.isEmpty()) return Result.success(Unit)
        return try {
            val uid = requireUserId()
            for (msgId in messageIds) {
                val ref = db.collection("chats").document(chatId).collection("messages").document(msgId)
                ref.update(
                    mapOf(
                        "status" to MessageStatus.READ.name,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            val chatSnap = db.collection("chats").document(chatId).get().await()
            if (chatSnap.exists() && chatSnap.getString("lastMessageSenderId") != uid) {
                db.collection("chats").document(chatId).update(
                    mapOf(
                        "lastMessageStatus" to MessageStatus.READ.name,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "chats/$chatId/messages")
            Result.failure(e)
        }
    }

    /**
     * Enforces the 5-second first-message rule: if the recipient has not replied within 5s,
     * deletes the initial Hi/Hello message and empty thread from both users' views.
     */
    suspend fun deleteExpiredFirstGreetingIfNoReply(chatId: String, firstMessageId: String): Result<Unit> {
        return try {
            val uid = requireUserId()
            val chatRef = db.collection("chats").document(chatId)
            val chatSnap = chatRef.get().await()
            if (!chatSnap.exists()) return Result.success(Unit)
            val chat = chatSnap.toObject(ChatThread::class.java) ?: return Result.success(Unit)
            if (!chat.firstMessagePendingReply || chat.firstMessageId != firstMessageId) {
                return Result.success(Unit)
            }
            val msgs = chatRef.collection("messages")
                .whereArrayContains("participantUids", uid)
                .get().await()
            val hasReply = msgs.documents.any { it.getString("senderId") != uid }
            if (hasReply) {
                chatRef.update(
                    mapOf(
                        "firstMessagePendingReply" to false,
                        "firstMessageId" to "",
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
                return Result.success(Unit)
            }

            // Delete message + thread + tombstone for peer
            val peerUid = chat.peerUid(uid)
            chatRef.collection("messages").document(firstMessageId).delete().await()
            chatRef.delete().await()
            mediaHelper.wipeChatMediaCache(chatId)
            createDeletionTombstone(uid, peerUid, chatId, "FIVE_SEC_TIMEOUT")
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, "chats/$chatId")
            Result.failure(e)
        }
    }

    /**
     * Deletes all messages and shared files in a chat for both devices and leaves an offline
     * deletion tombstone so offline peers wipe on reconnect.
     */
    suspend fun wipeChatAndNotifyPeer(
        chatId: String,
        peerUid: String,
        reason: String
    ): Result<Unit> {
        return try {
            val uid = requireUserId()
            val chatRef = db.collection("chats").document(chatId)
            val msgSnaps = chatRef.collection("messages")
                .whereArrayContains("participantUids", uid)
                .get().await()
            for (doc in msgSnaps.documents) {
                doc.reference.delete().await()
            }
            if (chatRef.get().await().exists()) {
                chatRef.delete().await()
            }
            mediaHelper.wipeChatMediaCache(chatId)
            createDeletionTombstone(uid, peerUid, chatId, reason)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, "chats/$chatId")
            Result.failure(e)
        }
    }

    /**
     * Triggered on account logout: deletes all active chats, encrypted files, and writes
     * deletion tombstones for every peer (applied immediately or when offline device reconnects).
     */
    suspend fun wipeAllChatsOnLogout(): Result<Unit> {
        return try {
            val uid = requireUserId()
            val chats = db.collection("chats")
                .whereArrayContains("participantUids", uid)
                .get().await()
                .toObjects(ChatThread::class.java)
            for (chat in chats) {
                val peerUid = chat.peerUid(uid)
                wipeChatAndNotifyPeer(chat.id, peerUid, "LOGOUT")
            }
            mediaHelper.wipeAllMediaCache()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, "chats")
            Result.failure(e)
        }
    }

    suspend fun applyAndAcknowledgeTombstone(tombstone: DeletionTombstone): Result<Unit> {
        return try {
            val uid = requireUserId()
            val chatRef = db.collection("chats").document(tombstone.chatId)
            val msgs = chatRef.collection("messages")
                .whereArrayContains("participantUids", uid)
                .get().await()
            for (doc in msgs.documents) {
                doc.reference.delete().await()
            }
            if (chatRef.get().await().exists()) {
                chatRef.delete().await()
            }
            mediaHelper.wipeChatMediaCache(tombstone.chatId)
            db.collection("deletion_tombstones").document(tombstone.id).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, "deletion_tombstones/${tombstone.id}")
            Result.failure(e)
        }
    }

    private suspend fun createDeletionTombstone(
        senderId: String,
        targetUid: String,
        chatId: String,
        reason: String
    ) {
        val tombId = "tomb_${UUID.randomUUID().toString().replace("-", "").take(20)}"
        val uidA = if (senderId < targetUid) senderId else targetUid
        val uidB = if (senderId < targetUid) targetUid else senderId
        db.collection("deletion_tombstones").document(tombId).set(
            mapOf(
                "senderId" to senderId,
                "targetUid" to targetUid,
                "participantUids" to listOf(uidA, uidB),
                "chatId" to chatId,
                "reason" to reason,
                "createdAt" to FieldValue.serverTimestamp()
            )
        ).await()
    }
}
