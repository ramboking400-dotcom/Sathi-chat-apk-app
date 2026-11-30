package com.example.ui.viewmodel

import android.app.Activity
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.crypto.E2eeCryptoManager
import com.example.data.local.DeletionPolicy
import com.example.data.local.ThemeMode
import com.example.data.local.UserPreferencesRepository
import com.example.data.model.UserAccount
import com.example.data.repository.AuthAndUserRepository
import com.example.data.repository.ChatRepository
import com.example.data.repository.EmailVerificationSendResult
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.PhoneAuthCredential
import com.google.firebase.auth.PhoneAuthProvider
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface AccountGateState {
    data object Loading : AccountGateState
    data object NeedsRegistration : AccountGateState
    data class NeedsOtpVerification(val account: UserAccount) : AccountGateState
    data class NeedsDeviceTransferAuth(val account: UserAccount, val localDeviceId: String) : AccountGateState
    data class Ready(val account: UserAccount) : AccountGateState
    data class Error(val message: String) : AccountGateState
}

class SessionViewModel(
    private val currentUserId: String,
    private val authUserRepo: AuthAndUserRepository,
    private val chatRepo: ChatRepository,
    private val preferences: UserPreferencesRepository,
    private val cryptoManager: E2eeCryptoManager
) : ViewModel() {

    private val _localDeviceId = MutableStateFlow("")
    val localDeviceId: StateFlow<String> = _localDeviceId.asStateFlow()

    private val _biometricUnlocked = MutableStateFlow(false)
    val biometricUnlocked: StateFlow<Boolean> = _biometricUnlocked.asStateFlow()

    private val _actionMessage = MutableStateFlow<String?>(null)
    val actionMessage: StateFlow<String?> = _actionMessage.asStateFlow()

    private val _isActionError = MutableStateFlow(false)
    val isActionError: StateFlow<Boolean> = _isActionError.asStateFlow()

    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

    private val _otpVerificationId = MutableStateFlow<String?>(null)
    val otpVerificationId: StateFlow<String?> = _otpVerificationId.asStateFlow()

    private val _smsFallbackNote = MutableStateFlow<String?>(null)
    val smsFallbackNote: StateFlow<String?> = _smsFallbackNote.asStateFlow()

    private var lastResendToken: PhoneAuthProvider.ForceResendingToken? = null
    private var lastOtpPhoneNumber: String? = null

    val localPrefs = preferences.preferencesFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000L),
        initialValue = com.example.data.local.LocalAppPreferences()
    )

    val accountGateState: StateFlow<AccountGateState> = authUserRepo.observeUserAccount(currentUserId)
        .map { account ->
            val devId = _localDeviceId.value.ifBlank { preferences.getOrCreateLocalDeviceId().also { _localDeviceId.value = it } }
            when {
                account == null -> AccountGateState.NeedsRegistration
                !account.phoneVerified -> AccountGateState.NeedsOtpVerification(account)
                account.activeDeviceId != devId -> AccountGateState.NeedsDeviceTransferAuth(account, devId)
                else -> AccountGateState.Ready(account)
            }
        }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val rootError = firestoreError ?: error
            emit(AccountGateState.Error(rootError.message ?: "Failed to load account"))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = AccountGateState.Loading
        )

    init {
        viewModelScope.launch {
            _localDeviceId.value = preferences.getOrCreateLocalDeviceId()
        }
        // Continuously process cross-device offline deletion tombstones whenever signed in
        viewModelScope.launch {
            chatRepo.observeDeletionTombstones(currentUserId)
                .catch { error ->
                    val fe = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (fe == null && error is CancellationException) throw error
                }
                .collect { tombstones ->
                    for (tombstone in tombstones) {
                        chatRepo.applyAndAcknowledgeTombstone(tombstone)
                    }
                }
        }
    }

    fun unlockBiometrics() {
        _biometricUnlocked.value = true
    }

    fun clearMessage() {
        _actionMessage.value = null
        _isActionError.value = false
    }

    fun submitRegistration(
        displayName: String,
        rawPhoneNumber: String,
        email: String,
        devicePin: String
    ) {
        viewModelScope.launch {
            _isBusy.value = true
            _actionMessage.value = null
            _isActionError.value = false
            val firebaseUser = authUserRepo.currentFirebaseUser()
            val isGoogleEmailVerified = firebaseUser?.isEmailVerified == true &&
                firebaseUser.email.equals(email.trim(), ignoreCase = true)

            val res = authUserRepo.registerOrUpdateUserAccount(
                displayName = displayName,
                rawPhoneNumber = rawPhoneNumber,
                email = email,
                devicePin = devicePin,
                phoneVerified = false,
                emailVerified = isGoogleEmailVerified
            )
            _isBusy.value = false
            res.onFailure {
                _isActionError.value = true
                _actionMessage.value = it.localizedMessage ?: "Registration failed"
            }
        }
    }

    fun requestPhoneOtp(activity: Activity, e164Phone: String) {
        val normalizedPhone = E2eeCryptoManager.normalizePhoneE164(e164Phone)
        val resendToken = if (lastOtpPhoneNumber == normalizedPhone) lastResendToken else null
        lastOtpPhoneNumber = normalizedPhone

        _isBusy.value = true
        _smsFallbackNote.value = null
        _actionMessage.value = null
        _isActionError.value = false

        authUserRepo.startPhoneOtpVerification(
            activity = activity,
            e164Phone = normalizedPhone,
            forceResendingToken = resendToken,
            onCodeSent = { verId, token ->
                _isBusy.value = false
                _otpVerificationId.value = verId
                lastResendToken = token
                _smsFallbackNote.value = null
                _isActionError.value = false
                _actionMessage.value = "OTP sent to $normalizedPhone via SMS."
            },
            onAutoVerified = { credential ->
                viewModelScope.launch {
                    completeFirebasePhoneCredential(credential, normalizedPhone)
                }
            },
            onError = { msg ->
                _isBusy.value = false
                _smsFallbackNote.value = msg
                _isActionError.value = true
                _actionMessage.value = msg
            }
        )
    }

    fun verifyOtpCode(
        phoneNumber: String,
        code: String
    ) {
        viewModelScope.launch {
            val cleanCode = code.trim()
            if (cleanCode.length != 6 || !cleanCode.all { it.isDigit() }) {
                _isActionError.value = true
                _actionMessage.value = "Enter a valid 6-digit OTP code."
                return@launch
            }
            val verId = _otpVerificationId.value
            if (verId.isNullOrBlank()) {
                _isActionError.value = true
                _actionMessage.value = "Tap 'Send OTP Code' first to request a Firebase SMS OTP."
                return@launch
            }
            _isBusy.value = true
            _actionMessage.value = null
            _isActionError.value = false
            val credential = PhoneAuthProvider.getCredential(verId, cleanCode)
            completeFirebasePhoneCredential(credential, phoneNumber)
        }
    }

    private suspend fun completeFirebasePhoneCredential(credential: PhoneAuthCredential, phoneNumber: String) {
        val linkResult = authUserRepo.linkVerifiedPhoneCredential(credential)
        val linkError = linkResult.exceptionOrNull()
        val errorCode = (linkError as? FirebaseAuthException)?.errorCode
        val alreadyLinkedVerifiedPhone = isAlreadyLinkedAuthError(errorCode)

        if (linkResult.isFailure && !alreadyLinkedVerifiedPhone) {
            _isBusy.value = false
            _isActionError.value = true
            _actionMessage.value = when (errorCode) {
                "ERROR_INVALID_VERIFICATION_CODE" ->
                    "Incorrect 6-digit OTP code. Check the SMS and try again."
                "ERROR_SESSION_EXPIRED" ->
                    "This OTP code has expired. Tap 'Resend OTP' to receive a new code."
                else -> linkError?.localizedMessage ?: "Phone OTP verification failed."
            }
            return
        }

        val profileRes = authUserRepo.markPhoneVerifiedInProfile(phoneNumber)
        _isBusy.value = false
        if (profileRes.isFailure) {
            _isActionError.value = true
            _actionMessage.value = profileRes.exceptionOrNull()?.localizedMessage
                ?: "Failed to save phone verification status."
        } else {
            _otpVerificationId.value = null
            lastResendToken = null
            _smsFallbackNote.value = null
            _isActionError.value = false
            _actionMessage.value = "Mobile number verified successfully."
        }
    }

    fun sendEmailVerificationLink(targetEmail: String = "") {
        viewModelScope.launch {
            _isBusy.value = true
            _actionMessage.value = null
            _isActionError.value = false
            val res = authUserRepo.sendEmailVerification(targetEmail)
            _isBusy.value = false
            res.onSuccess { outcome ->
                _isActionError.value = false
                _actionMessage.value = when (outcome) {
                    is EmailVerificationSendResult.AlreadyVerified ->
                        "Email ${outcome.email} is already verified."
                    is EmailVerificationSendResult.Sent ->
                        "Verification link sent to ${outcome.targetEmail}. Open the link in your inbox, then tap Refresh Status."
                }
            }.onFailure {
                _isActionError.value = true
                _actionMessage.value = it.localizedMessage ?: "Could not send verification email."
            }
        }
    }

    fun refreshEmailVerification(email: String) {
        viewModelScope.launch {
            _isBusy.value = true
            val res = authUserRepo.refreshEmailVerificationStatus(email)
            res.onSuccess { verified ->
                if (verified) {
                    val markRes = authUserRepo.markEmailVerifiedInProfile(email)
                    if (markRes.isSuccess) {
                        _isActionError.value = false
                        _actionMessage.value = "Email verified successfully."
                    } else {
                        _isActionError.value = true
                        _actionMessage.value = markRes.exceptionOrNull()?.localizedMessage
                            ?: "Email verified in Firebase Auth, but failed to update profile."
                    }
                } else {
                    _isActionError.value = true
                    _actionMessage.value = "Email is still unverified. Open the link sent to $email, then tap Refresh Status."
                }
            }.onFailure {
                _isActionError.value = true
                _actionMessage.value = it.localizedMessage ?: "Failed to refresh email verification."
            }
            _isBusy.value = false
        }
    }

    fun authorizeNewDevice(account: UserAccount, enteredPin: String) {
        viewModelScope.launch {
            _isBusy.value = true
            val res = authUserRepo.authorizeCurrentDeviceWithPin(account, enteredPin)
            _isBusy.value = false
            res.onSuccess {
                _actionMessage.value = "This device is now authorized. Previous device session revoked."
            }.onFailure {
                _actionMessage.value = it.localizedMessage ?: "Device authorization failed"
            }
        }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { preferences.setThemeMode(mode) }
    }

    fun updateSettings(
        account: UserAccount,
        readReceiptsEnabled: Boolean = account.readReceiptsEnabled,
        showLastSeen: Boolean = account.showLastSeen,
        deletionPolicy: DeletionPolicy = DeletionPolicy.fromString(account.deletionPolicy),
        screenshotAlertDelete: Boolean = account.screenshotAlertDelete,
        biometricLockEnabled: Boolean = account.biometricLockEnabled,
        notificationsEnabled: Boolean = account.notificationsEnabled,
        notificationPreviewEnabled: Boolean = account.notificationPreviewEnabled,
        newDevicePin: String? = null
    ) {
        viewModelScope.launch {
            _isBusy.value = true
            preferences.setDeletionPolicy(deletionPolicy)
            val res = authUserRepo.updateSettings(
                account = account,
                readReceiptsEnabled = readReceiptsEnabled,
                showLastSeen = showLastSeen,
                deletionPolicy = deletionPolicy.name,
                screenshotAlertDelete = screenshotAlertDelete,
                biometricLockEnabled = biometricLockEnabled,
                notificationsEnabled = notificationsEnabled,
                notificationPreviewEnabled = notificationPreviewEnabled,
                newDevicePin = newDevicePin
            )
            _isBusy.value = false
            res.onFailure { _actionMessage.value = it.localizedMessage ?: "Failed to update settings" }
        }
    }

    fun setPresenceOnline(account: UserAccount?, online: Boolean) {
        val acc = account ?: return
        viewModelScope.launch {
            authUserRepo.updatePresence(acc.phoneNumber, online)
        }
    }

    fun handleAppClosingDeletion(account: UserAccount?) {
        val acc = account ?: return
        if (DeletionPolicy.fromString(acc.deletionPolicy) == DeletionPolicy.ON_APP_CLOSE) {
            viewModelScope.launch(NonCancellable) {
                chatRepo.wipeAllChatsOnLogout()
            }
        }
    }

    fun secureLogout(
        account: UserAccount?,
        credentialManager: CredentialManager,
        onComplete: () -> Unit = {}
    ) {
        viewModelScope.launch {
            _isBusy.value = true
            withContext(NonCancellable) {
                if (account != null) {
                    val policy = DeletionPolicy.fromString(account.deletionPolicy)
                    if (policy == DeletionPolicy.ON_LOGOUT || policy == DeletionPolicy.ON_APP_CLOSE || policy == DeletionPolicy.ON_LEAVE_CHAT) {
                        chatRepo.wipeAllChatsOnLogout()
                    }
                    authUserRepo.updatePresence(account.phoneNumber, false)
                }
                runCatching {
                    credentialManager.clearCredentialState(ClearCredentialStateRequest())
                }
                authUserRepo.signOutFirebase()
                _isBusy.value = false
                onComplete()
            }
        }
    }

    fun getSafetyKeyFingerprint(): String =
        E2eeCryptoManager.sha256Hex(cryptoManager.getPublicKeyBase64())
            .take(32)
            .chunked(4)
            .joinToString(" ")
            .uppercase()

    companion object {
        private val ALREADY_LINKED_ERROR_CODES = setOf(
            "ERROR_CREDENTIAL_ALREADY_IN_USE",
            "ERROR_ACCOUNT_EXISTS_WITH_DIFFERENT_CREDENTIAL",
            "ERROR_PROVIDER_ALREADY_LINKED"
        )

        internal fun isAlreadyLinkedAuthError(errorCode: String?): Boolean =
            errorCode != null && errorCode in ALREADY_LINKED_ERROR_CODES
    }
}
