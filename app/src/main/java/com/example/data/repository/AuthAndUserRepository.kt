package com.example.data.repository

import android.app.Activity
import android.util.Log
import com.example.crypto.E2eeCryptoManager
import com.example.data.local.UserPreferencesRepository
import com.example.data.model.UserAccount
import com.google.firebase.Firebase
import com.google.firebase.FirebaseException
import com.google.firebase.FirebaseTooManyRequestsException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthMissingActivityForRecaptchaException
import com.google.firebase.auth.FirebaseAuthRecentLoginRequiredException
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.PhoneAuthCredential
import com.google.firebase.auth.PhoneAuthOptions
import com.google.firebase.auth.PhoneAuthProvider
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

sealed interface OtpSendResult {
    data class CodeSent(val verificationId: String, val isFirebaseSms: Boolean) : OtpSendResult
    data class AutoVerified(val message: String) : OtpSendResult
}

sealed interface EmailVerificationSendResult {
    data class Sent(val targetEmail: String) : EmailVerificationSendResult
    data class AlreadyVerified(val email: String) : EmailVerificationSendResult
}

class AuthAndUserRepository(
    private val db: FirebaseFirestore,
    private val cryptoManager: E2eeCryptoManager,
    private val preferences: UserPreferencesRepository,
    private val auth: FirebaseAuth = Firebase.auth
) {

    fun currentFirebaseUser(): FirebaseUser? = auth.currentUser

    fun signOutFirebase() {
        auth.signOut()
    }

    private fun requireUserId(): String {
        return auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")
    }

    fun observeUserAccount(userId: String): Flow<UserAccount?> = flow {
        if (userId.isBlank()) {
            emit(null)
            return@flow
        }
        val path = "users/$userId"
        emitAll(
            db.collection("users").document(userId)
                .snapshots()
                .map { snap ->
                    if (!snap.exists()) null
                    else snap.toObject(UserAccount::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(exceptionToLog, OperationType.GET, path)
                    }
                    throw error
                }
        )
    }

    suspend fun getUserAccount(userId: String): Result<UserAccount?> {
        val path = "users/$userId"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Refusing cross-user read" }
            val snap = db.collection("users").document(uid).get().await()
            val account = if (snap.exists()) {
                snap.toObject(UserAccount::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            } else null
            Result.success(account)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, path)
            Result.failure(e)
        }
    }

    suspend fun registerOrUpdateUserAccount(
        displayName: String,
        rawPhoneNumber: String,
        email: String,
        devicePin: String,
        phoneVerified: Boolean,
        emailVerified: Boolean
    ): Result<UserAccount> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        val path = "users/$uid"
        return try {
            val normalizedPhone = E2eeCryptoManager.normalizePhoneE164(rawPhoneNumber)
            require(normalizedPhone.length in 5..24) { "Enter a valid mobile phone number with country code" }
            val cleanName = displayName.trim().take(80)
            require(cleanName.isNotEmpty()) { "Display name is required" }
            val cleanEmail = email.trim().take(160)
            require(cleanEmail.contains("@") && cleanEmail.length >= 3) { "Enter a valid email address" }

            val deviceId = preferences.getOrCreateLocalDeviceId()
            val deviceName = preferences.getDeviceModelName()
            val publicKey = cryptoManager.getPublicKeyBase64()
            val pinHash = if (devicePin.isNotBlank()) E2eeCryptoManager.sha256Hex(devicePin.trim()) else ""

            val existingSnap = db.collection("users").document(uid).get().await()
            if (!existingSnap.exists()) {
                val payload = mapOf(
                    "userId" to uid,
                    "displayName" to cleanName,
                    "phoneNumber" to normalizedPhone,
                    "phoneVerified" to phoneVerified,
                    "email" to cleanEmail,
                    "emailVerified" to emailVerified,
                    "activeDeviceId" to deviceId,
                    "activeDeviceName" to deviceName,
                    "deviceLockCodeHash" to pinHash,
                    "publicKeyBase64" to publicKey,
                    "readReceiptsEnabled" to true,
                    "showLastSeen" to true,
                    "deletionPolicy" to "ON_LOGOUT",
                    "screenshotAlertDelete" to true,
                    "biometricLockEnabled" to false,
                    "notificationsEnabled" to true,
                    "notificationPreviewEnabled" to false,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                db.collection("users").document(uid).set(payload).await()
            } else {
                val updates = mutableMapOf<String, Any>(
                    "displayName" to cleanName,
                    "phoneNumber" to normalizedPhone,
                    "phoneVerified" to phoneVerified,
                    "email" to cleanEmail,
                    "emailVerified" to emailVerified,
                    "activeDeviceId" to deviceId,
                    "activeDeviceName" to deviceName,
                    "publicKeyBase64" to publicKey,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                if (pinHash.isNotBlank()) {
                    updates["deviceLockCodeHash"] = pinHash
                }
                db.collection("users").document(uid).update(updates).await()
            }

            syncDirectoryProfile(
                uid = uid,
                phoneNumber = normalizedPhone,
                displayName = cleanName,
                publicKey = publicKey,
                online = true,
                showLastSeen = true,
                readReceiptsEnabled = true
            )

            val saved = db.collection("users").document(uid).get().await()
                .toObject(UserAccount::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                ?: error("Account failed to load after save")
            Result.success(saved)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun syncDirectoryProfile(
        uid: String,
        phoneNumber: String,
        displayName: String,
        publicKey: String,
        online: Boolean,
        showLastSeen: Boolean,
        readReceiptsEnabled: Boolean
    ): Result<Unit> {
        val normalized = E2eeCryptoManager.normalizePhoneE164(phoneNumber)
        if (normalized.length < 5) return Result.success(Unit)
        val phoneHash = E2eeCryptoManager.sha256Hex(normalized)
        val path = "directory/$phoneHash"
        return try {
            val docRef = db.collection("directory").document(phoneHash)
            val snap = docRef.get().await()
            if (!snap.exists()) {
                docRef.set(
                    mapOf(
                        "userId" to uid,
                        "phoneHash" to phoneHash,
                        "displayName" to displayName.take(80),
                        "publicKeyBase64" to publicKey,
                        "online" to online,
                        "lastSeen" to FieldValue.serverTimestamp(),
                        "showLastSeen" to showLastSeen,
                        "readReceiptsEnabled" to readReceiptsEnabled,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                docRef.update(
                    mapOf(
                        "displayName" to displayName.take(80),
                        "publicKeyBase64" to publicKey,
                        "online" to online,
                        "lastSeen" to FieldValue.serverTimestamp(),
                        "showLastSeen" to showLastSeen,
                        "readReceiptsEnabled" to readReceiptsEnabled,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun updatePresence(phoneNumber: String, online: Boolean): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.success(Unit)
        val normalized = E2eeCryptoManager.normalizePhoneE164(phoneNumber)
        if (normalized.length < 5) return Result.success(Unit)
        val phoneHash = E2eeCryptoManager.sha256Hex(normalized)
        val path = "directory/$phoneHash"
        return try {
            val docRef = db.collection("directory").document(phoneHash)
            val snap = docRef.get().await()
            if (snap.exists() && snap.getString("userId") == uid) {
                docRef.update(
                    mapOf(
                        "online" to online,
                        "lastSeen" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    fun startPhoneOtpVerification(
        activity: Activity,
        e164Phone: String,
        forceResendingToken: PhoneAuthProvider.ForceResendingToken? = null,
        onCodeSent: (String, PhoneAuthProvider.ForceResendingToken) -> Unit,
        onAutoVerified: (PhoneAuthCredential) -> Unit,
        onError: (String) -> Unit
    ) {
        val normalizedPhone = E2eeCryptoManager.normalizePhoneE164(e164Phone)
        if (!normalizedPhone.startsWith("+") || normalizedPhone.length < 6) {
            onError("Enter a valid mobile phone number in international format (e.g. +15551234567).")
            return
        }

        val optionsBuilder = PhoneAuthOptions.newBuilder(auth)
            .setPhoneNumber(normalizedPhone)
            .setTimeout(60L, TimeUnit.SECONDS)
            .setActivity(activity)
            .setCallbacks(object : PhoneAuthProvider.OnVerificationStateChangedCallbacks() {
                override fun onVerificationCompleted(credential: PhoneAuthCredential) {
                    onAutoVerified(credential)
                }

                override fun onVerificationFailed(e: FirebaseException) {
                    val code = (e as? FirebaseAuthException)?.errorCode
                    Log.e("SathiPhoneOtp", "Firebase Phone Auth failed (code=$code): ${e.message}", e)
                    val userMessage = when (e) {
                        is FirebaseAuthInvalidCredentialsException ->
                            "Invalid phone number or verification setup (${e.errorCode}): ${e.localizedMessage ?: "Check phone number format."}"
                        is FirebaseTooManyRequestsException ->
                            "Too many SMS OTP requests from this device or project. Please wait and try again."
                        is FirebaseAuthMissingActivityForRecaptchaException ->
                            "Security verification could not attach to the active screen. Please try again."
                        else -> e.localizedMessage ?: "SMS OTP could not be sent via Firebase Phone Auth."
                    }
                    onError(userMessage)
                }

                override fun onCodeSent(
                    verificationId: String,
                    token: PhoneAuthProvider.ForceResendingToken
                ) {
                    onCodeSent(verificationId, token)
                }
            })

        if (forceResendingToken != null) {
            optionsBuilder.setForceResendingToken(forceResendingToken)
        }

        try {
            PhoneAuthProvider.verifyPhoneNumber(optionsBuilder.build())
        } catch (e: Exception) {
            Log.e("SathiPhoneOtp", "Failed to start PhoneAuthProvider.verifyPhoneNumber", e)
            onError(e.localizedMessage ?: "Unable to start SMS OTP verification.")
        }
    }

    suspend fun linkVerifiedPhoneCredential(credential: PhoneAuthCredential): Result<Unit> {
        return try {
            val user = auth.currentUser ?: error("Not signed in")
            user.updatePhoneNumber(credential).await()
            user.reload().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("SathiPhoneOtp", "linkVerifiedPhoneCredential failed: ${(e as? FirebaseAuthException)?.errorCode} - ${e.message}", e)
            Result.failure(e)
        }
    }

    suspend fun sendEmailVerification(targetEmail: String = ""): Result<EmailVerificationSendResult> {
        return try {
            val user = auth.currentUser ?: error("Not signed in")
            runCatching { user.reload().await() }
            val cleanTarget = targetEmail.trim()
            val authEmail = user.email.orEmpty().trim()

            if (cleanTarget.isNotEmpty() && !authEmail.equals(cleanTarget, ignoreCase = true)) {
                user.verifyBeforeUpdateEmail(cleanTarget).await()
                Result.success(EmailVerificationSendResult.Sent(cleanTarget))
            } else {
                val resolved = authEmail.ifEmpty { cleanTarget }
                if (user.isEmailVerified) {
                    if (resolved.isNotEmpty()) {
                        markEmailVerifiedInProfile(resolved)
                    }
                    Result.success(EmailVerificationSendResult.AlreadyVerified(resolved))
                } else {
                    user.sendEmailVerification().await()
                    Result.success(EmailVerificationSendResult.Sent(resolved))
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: FirebaseAuthRecentLoginRequiredException) {
            Log.w("SathiEmailAuth", "Recent login required before updating/verifying email", e)
            Result.failure(
                IllegalStateException(
                    "For security, please sign out and sign back in with Google before verifying a different email address."
                )
            )
        } catch (e: Exception) {
            Log.e("SathiEmailAuth", "sendEmailVerification failed: ${(e as? FirebaseAuthException)?.errorCode} - ${e.message}", e)
            Result.failure(e)
        }
    }

    suspend fun refreshEmailVerificationStatus(expectedEmail: String = ""): Result<Boolean> {
        return try {
            val user = auth.currentUser ?: error("Not signed in")
            user.reload().await()
            val cleanExpected = expectedEmail.trim()
            val matchesTarget = cleanExpected.isEmpty() || user.email.orEmpty().equals(cleanExpected, ignoreCase = true)
            Result.success(user.isEmailVerified && matchesTarget)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("SathiEmailAuth", "refreshEmailVerificationStatus failed", e)
            Result.failure(e)
        }
    }

    suspend fun markPhoneVerifiedInProfile(phoneNumber: String): Result<Unit> {
        val path = "users/${auth.currentUser?.uid ?: "unauthenticated"}"
        return try {
            val uid = requireUserId()
            val normalized = E2eeCryptoManager.normalizePhoneE164(phoneNumber)
            db.collection("users").document(uid).update(
                mapOf(
                    "phoneNumber" to normalized,
                    "phoneVerified" to true,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun markEmailVerifiedInProfile(email: String): Result<Unit> {
        val path = "users/${auth.currentUser?.uid ?: "unauthenticated"}"
        return try {
            val uid = requireUserId()
            db.collection("users").document(uid).update(
                mapOf(
                    "email" to email.trim().take(160),
                    "emailVerified" to true,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun authorizeCurrentDeviceWithPin(
        account: UserAccount,
        enteredPin: String
    ): Result<Unit> {
        val path = "users/${account.userId}"
        return try {
            val uid = requireUserId()
            check(uid == account.userId)
            if (account.deviceLockCodeHash.isNotBlank()) {
                val enteredHash = E2eeCryptoManager.sha256Hex(enteredPin.trim())
                require(enteredHash == account.deviceLockCodeHash) {
                    "Incorrect device transfer PIN."
                }
            }
            val newDeviceId = preferences.getOrCreateLocalDeviceId()
            val newDeviceName = preferences.getDeviceModelName()
            val newPubKey = cryptoManager.getPublicKeyBase64()
            db.collection("users").document(uid).update(
                mapOf(
                    "activeDeviceId" to newDeviceId,
                    "activeDeviceName" to newDeviceName,
                    "publicKeyBase64" to newPubKey,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            syncDirectoryProfile(
                uid = uid,
                phoneNumber = account.phoneNumber,
                displayName = account.displayName,
                publicKey = newPubKey,
                online = true,
                showLastSeen = account.showLastSeen,
                readReceiptsEnabled = account.readReceiptsEnabled
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateSettings(
        account: UserAccount,
        readReceiptsEnabled: Boolean = account.readReceiptsEnabled,
        showLastSeen: Boolean = account.showLastSeen,
        deletionPolicy: String = account.deletionPolicy,
        screenshotAlertDelete: Boolean = account.screenshotAlertDelete,
        biometricLockEnabled: Boolean = account.biometricLockEnabled,
        notificationsEnabled: Boolean = account.notificationsEnabled,
        notificationPreviewEnabled: Boolean = account.notificationPreviewEnabled,
        newDevicePin: String? = null
    ): Result<Unit> {
        val path = "users/${account.userId}"
        return try {
            val uid = requireUserId()
            check(uid == account.userId)
            val updates = mutableMapOf<String, Any>(
                "readReceiptsEnabled" to readReceiptsEnabled,
                "showLastSeen" to showLastSeen,
                "deletionPolicy" to deletionPolicy,
                "screenshotAlertDelete" to screenshotAlertDelete,
                "biometricLockEnabled" to biometricLockEnabled,
                "notificationsEnabled" to notificationsEnabled,
                "notificationPreviewEnabled" to notificationPreviewEnabled,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (!newDevicePin.isNullOrBlank()) {
                updates["deviceLockCodeHash"] = E2eeCryptoManager.sha256Hex(newDevicePin.trim())
            }
            db.collection("users").document(uid).update(updates).await()
            preferences.setBiometricLockEnabled(biometricLockEnabled)
            syncDirectoryProfile(
                uid = uid,
                phoneNumber = account.phoneNumber,
                displayName = account.displayName,
                publicKey = account.publicKeyBase64,
                online = true,
                showLastSeen = showLastSeen,
                readReceiptsEnabled = readReceiptsEnabled
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }
}
