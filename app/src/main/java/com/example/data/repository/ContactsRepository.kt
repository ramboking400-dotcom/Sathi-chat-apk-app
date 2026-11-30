package com.example.data.repository

import android.content.Context
import android.provider.ContactsContract
import com.example.crypto.E2eeCryptoManager
import com.example.data.model.DirectoryEntry
import com.example.data.model.SyncedContact
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

class ContactsRepository(
    private val context: Context,
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {

    private fun requireUserId(): String {
        return auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing contacts.")
    }

    fun observeSyncedContacts(userId: String): Flow<List<SyncedContact>> = flow {
        if (userId.isBlank()) {
            emit(emptyList())
            return@flow
        }
        val path = "users/$userId/contacts"
        emitAll(
            db.collection("users").document(userId).collection("contacts")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        SyncedContact::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedBy { it.displayName.lowercase() }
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

    fun observePeerPresence(phoneHash: String): Flow<DirectoryEntry?> = flow {
        if (phoneHash.length != 64) {
            emit(null)
            return@flow
        }
        val path = "directory/$phoneHash"
        emitAll(
            db.collection("directory").document(phoneHash)
                .snapshots()
                .map { snap ->
                    if (!snap.exists()) null
                    else snap.toObject(DirectoryEntry::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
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

    /**
     * Privacy-preserving contact sync:
     * Reads phone numbers locally, hashes each E.164 number with SHA-256,
     * looks up /directory/{phoneHash} via single get() without uploading or exposing the contact list.
     * NEVER creates an empty chat thread.
     */
    suspend fun syncPhoneBookContacts(defaultCountryCode: String = "+1"): Result<Int> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        return try {
            val phoneEntries = withContext(Dispatchers.IO) { readLocalDeviceContacts(defaultCountryCode) }
            var matchedCount = 0
            for ((localName, normalizedPhone) in phoneEntries) {
                val hash = E2eeCryptoManager.sha256Hex(normalizedPhone)
                val dirSnap = db.collection("directory").document(hash).get().await()
                if (dirSnap.exists()) {
                    val entry = dirSnap.toObject(
                        DirectoryEntry::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ) ?: continue
                    if (entry.userId == uid) continue

                    upsertSyncedContact(
                        uid = uid,
                        contactUid = entry.userId,
                        displayName = localName.ifBlank { entry.displayName },
                        phoneHash = hash,
                        phoneMasked = E2eeCryptoManager.maskPhone(normalizedPhone),
                        publicKeyBase64 = entry.publicKeyBase64
                    )
                    matchedCount++
                }
            }
            Result.success(matchedCount)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, "directory")
            Result.failure(e)
        }
    }

    suspend fun findAndAddByPhoneNumber(rawPhoneNumber: String): Result<SyncedContact?> {
        val path = "directory"
        return try {
            val uid = requireUserId()
            val normalized = E2eeCryptoManager.normalizePhoneE164(rawPhoneNumber)
            require(normalized.length in 5..24) { "Please enter a valid phone number with country code (e.g., +15551234567)" }
            val hash = E2eeCryptoManager.sha256Hex(normalized)
            val snap = db.collection("directory").document(hash).get().await()
            if (!snap.exists()) {
                return Result.success(null)
            }
            val entry = snap.toObject(
                DirectoryEntry::class.java,
                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
            ) ?: return Result.success(null)

            require(entry.userId != uid) { "That phone number belongs to your own account." }

            val contact = upsertSyncedContact(
                uid = uid,
                contactUid = entry.userId,
                displayName = entry.displayName,
                phoneHash = hash,
                phoneMasked = E2eeCryptoManager.maskPhone(normalized),
                publicKeyBase64 = entry.publicKeyBase64
            )
            Result.success(contact)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, path)
            Result.failure(e)
        }
    }

    private suspend fun upsertSyncedContact(
        uid: String,
        contactUid: String,
        displayName: String,
        phoneHash: String,
        phoneMasked: String,
        publicKeyBase64: String
    ): SyncedContact {
        val docRef = db.collection("users").document(uid)
            .collection("contacts").document(contactUid)
        val existing = docRef.get().await()
        if (!existing.exists()) {
            docRef.set(
                mapOf(
                    "contactUid" to contactUid,
                    "displayName" to displayName.take(80),
                    "phoneHash" to phoneHash,
                    "phoneMasked" to phoneMasked.take(32),
                    "publicKeyBase64" to publicKeyBase64,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
        } else {
            docRef.update(
                mapOf(
                    "displayName" to displayName.take(80),
                    "phoneHash" to phoneHash,
                    "phoneMasked" to phoneMasked.take(32),
                    "publicKeyBase64" to publicKeyBase64,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
        }
        return docRef.get().await()
            .toObject(SyncedContact::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            ?: SyncedContact(
                id = contactUid,
                contactUid = contactUid,
                displayName = displayName,
                phoneHash = phoneHash,
                phoneMasked = phoneMasked,
                publicKeyBase64 = publicKeyBase64
            )
    }

    private fun readLocalDeviceContacts(defaultCountryCode: String): List<Pair<String, String>> {
        val results = mutableListOf<Pair<String, String>>()
        val seenNumbers = mutableSetOf<String>()
        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER
        )
        context.contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            projection,
            null,
            null,
            null
        )?.use { cursor ->
            val nameIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
            val numIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
            while (cursor.moveToNext() && results.size < 250) {
                val name = if (nameIdx >= 0) cursor.getString(nameIdx).orEmpty() else ""
                val rawNum = if (numIdx >= 0) cursor.getString(numIdx).orEmpty() else ""
                val normalized = E2eeCryptoManager.normalizePhoneE164(rawNum, defaultCountryCode)
                if (normalized.length >= 6 && seenNumbers.add(normalized)) {
                    results.add(name to normalized)
                }
            }
        }
        return results
    }
}
