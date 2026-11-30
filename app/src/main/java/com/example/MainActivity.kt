package com.example

import android.content.Intent
import android.os.Bundle
import android.net.Uri
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.call.CameraCapabilityChecker
import com.example.data.local.DeletionPolicy
import com.example.data.local.ThemeMode
import com.example.data.model.CallType
import com.example.data.model.DecryptedMessageUi
import com.example.data.model.MessageType
import com.example.data.model.UserAccount
import com.example.data.model.VideoQualityOption
import com.example.di.AppModule
import com.example.security.configureAppCheck
import com.example.ui.screens.AccountDeviceSettingsScreen
import com.example.ui.screens.AudioCallScreen
import com.example.ui.screens.BiometricUnlockScreen
import com.example.ui.screens.ChatScreen
import com.example.ui.screens.ContactsScreen
import com.example.ui.screens.DeviceTransferGateScreen
import com.example.ui.screens.DocumentViewerScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.LoginScreen
import com.example.ui.screens.MediaViewerScreen
import com.example.ui.screens.NotificationSettingsScreen
import com.example.ui.screens.OtpVerificationScreen
import com.example.ui.screens.PrivacySettingsScreen
import com.example.ui.screens.ProfileScreen
import com.example.ui.screens.RegistrationScreen
import com.example.ui.screens.SplashScreen
import com.example.ui.screens.VideoCallScreen
import com.example.ui.theme.ErrorCrimson
import com.example.ui.theme.MintGreen
import com.example.ui.theme.NavyBackground
import com.example.ui.theme.NavyElevated
import com.example.ui.theme.SathiChatTheme
import com.example.ui.theme.TextPrimaryDark
import com.example.ui.theme.TextSecondaryDark
import com.example.ui.viewmodel.AccountGateState
import com.example.ui.viewmodel.CallViewModel
import com.example.ui.viewmodel.ChatViewModel
import com.example.ui.viewmodel.HomeAndContactsViewModel
import com.example.ui.viewmodel.SessionViewModel
import com.google.firebase.auth.FirebaseAuth

class MainActivity : FragmentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        configureAppCheck(this, intent)
        enableEdgeToEdge()
        val app = application as SathiChatApp

        setContent {
            val prefs by app.preferences.preferencesFlow.collectAsStateWithLifecycle(
                initialValue = com.example.data.local.LocalAppPreferences()
            )
            val isDark = when (prefs.themeMode) {
                ThemeMode.DARK -> true
                ThemeMode.LIGHT -> false
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
            }

            SathiChatTheme(darkTheme = isDark) {
                SathiAppRoot(app = app)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        configureAppCheck(this, intent)
    }
}

@Composable
private fun SathiAppRoot(app: SathiChatApp) {
    var showSplash by rememberSaveable { mutableStateOf(true) }
    val firebaseAuth = remember { AppModule.provideFirebaseAuth() }
    var currentUser by remember { mutableStateOf(firebaseAuth.currentUser) }

    DisposableEffect(firebaseAuth) {
        val listener = FirebaseAuth.AuthStateListener { auth ->
            currentUser = auth.currentUser
        }
        firebaseAuth.addAuthStateListener(listener)
        onDispose { firebaseAuth.removeAuthStateListener(listener) }
    }

    if (showSplash) {
        SplashScreen(onFinished = { showSplash = false })
        return
    }

    val user = currentUser
    if (user == null) {
        LoginScreen(onAuthSuccess = { currentUser = firebaseAuth.currentUser })
    } else {
        val uid = user.uid
        key(uid) {
            AuthenticatedSathiHost(
                app = app,
                currentUserId = uid,
                firebaseEmail = user.email.orEmpty(),
                firebaseDisplayName = user.displayName.orEmpty(),
                onSignedOut = { currentUser = null }
            )
        }
    }
}

@Composable
private fun AuthenticatedSathiHost(
    app: SathiChatApp,
    currentUserId: String,
    firebaseEmail: String,
    firebaseDisplayName: String,
    onSignedOut: () -> Unit
) {
    val context = LocalContext.current
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val sessionViewModel: SessionViewModel = viewModel(
        key = "session_$currentUserId",
        factory = viewModelFactory {
            initializer {
                val appInstance = checkNotNull(this[APPLICATION_KEY]) as SathiChatApp
                SessionViewModel(
                    currentUserId = currentUserId,
                    authUserRepo = AppModule.provideAuthAndUserRepository(appInstance),
                    chatRepo = AppModule.provideChatRepository(appInstance),
                    preferences = AppModule.providePreferencesRepository(appInstance),
                    cryptoManager = AppModule.provideCryptoManager(appInstance)
                )
            }
        }
    )

    val homeViewModel: HomeAndContactsViewModel = viewModel(
        key = "home_$currentUserId",
        factory = viewModelFactory {
            initializer {
                val appInstance = checkNotNull(this[APPLICATION_KEY]) as SathiChatApp
                HomeAndContactsViewModel(
                    currentUserId = currentUserId,
                    chatRepo = AppModule.provideChatRepository(appInstance),
                    contactsRepo = AppModule.provideContactsRepository(appInstance),
                    callRepo = AppModule.provideCallRepository(appInstance),
                    cryptoManager = AppModule.provideCryptoManager(appInstance),
                    notificationHelper = AppModule.provideNotificationHelper(appInstance)
                )
            }
        }
    )

    val gateState by sessionViewModel.accountGateState.collectAsStateWithLifecycle()
    val isBusy by sessionViewModel.isBusy.collectAsStateWithLifecycle()
    val actionMessage by sessionViewModel.actionMessage.collectAsStateWithLifecycle()
    val isActionError by sessionViewModel.isActionError.collectAsStateWithLifecycle()
    val smsFallbackNote by sessionViewModel.smsFallbackNote.collectAsStateWithLifecycle()
    val localPrefs by sessionViewModel.localPrefs.collectAsStateWithLifecycle()
    val localDeviceId by sessionViewModel.localDeviceId.collectAsStateWithLifecycle()
    val biometricUnlocked by sessionViewModel.biometricUnlocked.collectAsStateWithLifecycle()

    val readyAccount = (gateState as? AccountGateState.Ready)?.account
    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner, readyAccount) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> sessionViewModel.setPresenceOnline(readyAccount, true)
                Lifecycle.Event.ON_STOP -> {
                    sessionViewModel.setPresenceOnline(readyAccount, false)
                    sessionViewModel.handleAppClosingDeletion(readyAccount)
                }
                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    when (val state = gateState) {
        AccountGateState.Loading -> {
            Box(
                modifier = Modifier.fillMaxSize().background(NavyBackground),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(color = MintGreen)
            }
        }
        is AccountGateState.Error -> {
            Box(
                modifier = Modifier.fillMaxSize().background(NavyBackground).padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(state.message, color = MaterialTheme.colorScheme.error)
                    Button(
                        onClick = {
                            sessionViewModel.secureLogout(null, credentialManager, onSignedOut)
                        }
                    ) { Text("Sign Out") }
                }
            }
        }
        AccountGateState.NeedsRegistration -> {
            RegistrationScreen(
                defaultEmail = firebaseEmail,
                defaultName = firebaseDisplayName,
                isBusy = isBusy,
                errorMessage = actionMessage,
                onSubmit = { name, phone, email, pin ->
                    sessionViewModel.submitRegistration(name, phone, email, pin)
                },
                onSignOut = { sessionViewModel.secureLogout(null, credentialManager, onSignedOut) }
            )
        }
        is AccountGateState.NeedsOtpVerification -> {
            OtpVerificationScreen(
                account = state.account,
                isBusy = isBusy,
                smsFallbackNote = smsFallbackNote,
                statusMessage = actionMessage,
                isErrorStatus = isActionError,
                onSendSmsOtp = { activity ->
                    sessionViewModel.requestPhoneOtp(activity, state.account.phoneNumber)
                },
                onVerifyOtp = { code ->
                    sessionViewModel.verifyOtpCode(state.account.phoneNumber, code)
                },
                onSendEmailVerification = {
                    sessionViewModel.sendEmailVerificationLink(state.account.email)
                },
                onRefreshEmailStatus = { sessionViewModel.refreshEmailVerification(state.account.email) },
                onSignOut = { sessionViewModel.secureLogout(state.account, credentialManager, onSignedOut) }
            )
        }
        is AccountGateState.NeedsDeviceTransferAuth -> {
            DeviceTransferGateScreen(
                account = state.account,
                localDeviceId = state.localDeviceId,
                isBusy = isBusy,
                statusMessage = actionMessage,
                onAuthorizeDevice = { pin -> sessionViewModel.authorizeNewDevice(state.account, pin) },
                onSignOut = { sessionViewModel.secureLogout(null, credentialManager, onSignedOut) }
            )
        }
        is AccountGateState.Ready -> {
            val account = state.account
            LaunchedEffect(account) {
                homeViewModel.bindAccount(account)
            }
            if (account.biometricLockEnabled && !biometricUnlocked) {
                BiometricUnlockScreen(
                    onUnlocked = sessionViewModel::unlockBiometrics,
                    onSignOut = { sessionViewModel.secureLogout(account, credentialManager, onSignedOut) }
                )
            } else {
                SathiMainNavHost(
                    app = app,
                    currentUserId = currentUserId,
                    account = account,
                    localDeviceId = localDeviceId,
                    themeMode = localPrefs.themeMode,
                    isBusy = isBusy,
                    sessionViewModel = sessionViewModel,
                    homeViewModel = homeViewModel,
                    onSecureLogout = {
                        sessionViewModel.secureLogout(account, credentialManager, onSignedOut)
                    }
                )
            }
        }
    }
}

private object Routes {
    const val HOME = "home"
    const val CONTACTS = "contacts"
    const val CHAT = "chat/{peerUid}/{peerName}/{peerPub}"
    const val PROFILE = "profile"
    const val PRIVACY = "privacy"
    const val NOTIFICATIONS = "notifications"
    const val DEVICE_SETTINGS = "device_settings"
    const val MEDIA_VIEWER = "media_viewer"
    const val DOC_VIEWER = "doc_viewer"
    const val CALL = "call/{peerUid}/{peerName}/{callType}/{quality}/{incomingCallId}"

    fun chat(peerUid: String, peerName: String, peerPub: String): String =
        "chat/${Uri.encode(peerUid)}/${Uri.encode(peerName)}/${Uri.encode(peerPub)}"

    fun call(
        peerUid: String,
        peerName: String,
        callType: CallType,
        quality: VideoQualityOption,
        incomingCallId: String = "none"
    ): String =
        "call/${Uri.encode(peerUid)}/${Uri.encode(peerName)}/${callType.name}/${quality.wireValue}/${Uri.encode(incomingCallId)}"
}

@Composable
private fun SathiMainNavHost(
    app: SathiChatApp,
    currentUserId: String,
    account: UserAccount,
    localDeviceId: String,
    themeMode: ThemeMode,
    isBusy: Boolean,
    sessionViewModel: SessionViewModel,
    homeViewModel: HomeAndContactsViewModel,
    onSecureLogout: () -> Unit
) {
    val navController = rememberNavController()
    val context = LocalContext.current

    val chatsState by homeViewModel.chatsState.collectAsStateWithLifecycle()
    val contactsState by homeViewModel.contactsState.collectAsStateWithLifecycle()
    val calls by homeViewModel.incomingCalls.collectAsStateWithLifecycle()
    val peerPresence by homeViewModel.peerPresenceMap.collectAsStateWithLifecycle()
    val isSyncing by homeViewModel.isSyncing.collectAsStateWithLifecycle()
    val syncStatus by homeViewModel.contactSyncStatus.collectAsStateWithLifecycle()

    var activeViewerMessage by remember { mutableStateOf<DecryptedMessageUi?>(null) }
    var activeViewerChatVm by remember { mutableStateOf<ChatViewModel?>(null) }
    var pendingVideoCallTarget by remember { mutableStateOf<Triple<String, String, String>?>(null) }

    NavHost(navController = navController, startDestination = Routes.HOME) {
        composable(Routes.HOME) {
            HomeScreen(
                currentUserId = currentUserId,
                chatsState = chatsState,
                calls = calls,
                peerPresence = peerPresence,
                onOpenChat = { peerUid, peerName, peerPub ->
                    navController.navigate(Routes.chat(peerUid, peerName, peerPub))
                },
                onOpenContacts = { navController.navigate(Routes.CONTACTS) },
                onOpenProfile = { navController.navigate(Routes.PROFILE) },
                onAcceptCall = { call ->
                    val type = CallType.fromString(call.callType)
                    val quality = VideoQualityOption.fromWire(call.requestedQuality)
                    navController.navigate(
                        Routes.call(call.callerId, call.callerName, type, quality, call.id)
                    )
                },
                onRejectCall = { call ->
                    homeViewModel.rejectIncomingCall(call.id)
                }
            )
        }

        composable(Routes.CONTACTS) {
            ContactsScreen(
                contactsState = contactsState,
                peerPresence = peerPresence,
                isSyncing = isSyncing,
                syncStatus = syncStatus,
                onBack = { navController.popBackStack() },
                onSyncPhoneBook = homeViewModel::syncPhoneContacts,
                onAddByPhone = homeViewModel::addContactByPhoneNumber,
                onStartChat = { contact ->
                    navController.navigate(
                        Routes.chat(contact.contactUid, contact.displayName, contact.publicKeyBase64)
                    )
                },
                onAudioCall = { contact ->
                    navController.navigate(
                        Routes.call(contact.contactUid, contact.displayName, CallType.AUDIO, VideoQualityOption.HD_700P)
                    )
                },
                onVideoCall = { contact ->
                    pendingVideoCallTarget = Triple(contact.contactUid, contact.displayName, contact.publicKeyBase64)
                }
            )
        }

        composable(
            route = Routes.CHAT,
            arguments = listOf(
                navArgument("peerUid") { type = NavType.StringType },
                navArgument("peerName") { type = NavType.StringType },
                navArgument("peerPub") { type = NavType.StringType }
            )
        ) { backStackEntry ->
            val peerUid = Uri.decode(backStackEntry.arguments?.getString("peerUid").orEmpty())
            val peerName = Uri.decode(backStackEntry.arguments?.getString("peerName").orEmpty())
            val peerPub = Uri.decode(backStackEntry.arguments?.getString("peerPub").orEmpty())

            val chatVm: ChatViewModel = viewModel(
                key = "chat_${currentUserId}_$peerUid",
                factory = viewModelFactory {
                    initializer {
                        val appInstance = checkNotNull(this[APPLICATION_KEY]) as SathiChatApp
                        ChatViewModel(
                            currentUserId = currentUserId,
                            myName = account.displayName,
                            peerUid = peerUid,
                            peerName = peerName,
                            peerPublicKey = peerPub,
                            readReceiptsEnabled = account.readReceiptsEnabled,
                            deletionPolicy = DeletionPolicy.fromString(account.deletionPolicy),
                            screenshotAlertDelete = account.screenshotAlertDelete,
                            chatRepo = AppModule.provideChatRepository(appInstance),
                            cryptoManager = AppModule.provideCryptoManager(appInstance),
                            mediaHelper = AppModule.provideMediaHelper(appInstance)
                        )
                    }
                }
            )

            val messagesState by chatVm.messagesState.collectAsStateWithLifecycle()
            val fiveSec by chatVm.fiveSecRemaining.collectAsStateWithLifecycle()
            val captureWarn by chatVm.captureWarning.collectAsStateWithLifecycle()
            val statusBanner by chatVm.statusBanner.collectAsStateWithLifecycle()
            val isSending by chatVm.isSending.collectAsStateWithLifecycle()

            ChatScreen(
                peerName = peerName,
                peerPresence = peerPresence[peerUid],
                messagesState = messagesState,
                fiveSecRemaining = fiveSec,
                captureWarning = captureWarn,
                statusBanner = statusBanner,
                isSending = isSending,
                safetyFingerprint = chatVm.getSafetyFingerprint(),
                onBack = { navController.popBackStack() },
                onSendMessage = chatVm::sendMessage,
                onSendMediaUri = chatVm::sendMediaFromUri,
                onSendCapturedPhoto = chatVm::sendCapturedCameraPhoto,
                onOpenMediaViewer = { msg ->
                    activeViewerMessage = msg
                    activeViewerChatVm = chatVm
                    navController.navigate(Routes.MEDIA_VIEWER)
                },
                onOpenDocumentViewer = { msg ->
                    activeViewerMessage = msg
                    activeViewerChatVm = chatVm
                    navController.navigate(Routes.DOC_VIEWER)
                },
                onAudioCall = {
                    navController.navigate(Routes.call(peerUid, peerName, CallType.AUDIO, VideoQualityOption.HD_700P))
                },
                onVideoCall = {
                    pendingVideoCallTarget = Triple(peerUid, peerName, peerPub)
                },
                onCaptureDetected = chatVm::onCaptureDetected,
                onDismissWarnings = chatVm::dismissWarnings,
                onWipeChat = chatVm::wipeChatNow,
                onLeaveChat = chatVm::onLeaveChatScreen
            )
        }

        composable(Routes.MEDIA_VIEWER) {
            val msg = activeViewerMessage
            val vm = activeViewerChatVm
            if (msg != null && vm != null) {
                MediaViewerScreen(
                    message = msg,
                    decryptFile = vm::decryptAttachmentToTempFile,
                    onCaptureDetected = vm::onCaptureDetected,
                    onBack = { navController.popBackStack() }
                )
            }
        }

        composable(Routes.DOC_VIEWER) {
            val msg = activeViewerMessage
            val vm = activeViewerChatVm
            if (msg != null && vm != null) {
                DocumentViewerScreen(
                    message = msg,
                    decryptFile = vm::decryptAttachmentToTempFile,
                    onCaptureDetected = vm::onCaptureDetected,
                    onBack = { navController.popBackStack() }
                )
            }
        }

        composable(
            route = Routes.CALL,
            arguments = listOf(
                navArgument("peerUid") { type = NavType.StringType },
                navArgument("peerName") { type = NavType.StringType },
                navArgument("callType") { type = NavType.StringType },
                navArgument("quality") { type = NavType.StringType },
                navArgument("incomingCallId") { type = NavType.StringType }
            )
        ) { backStackEntry ->
            val peerUid = Uri.decode(backStackEntry.arguments?.getString("peerUid").orEmpty())
            val peerName = Uri.decode(backStackEntry.arguments?.getString("peerName").orEmpty())
            val callType = CallType.fromString(backStackEntry.arguments?.getString("callType"))
            val quality = VideoQualityOption.fromWire(backStackEntry.arguments?.getString("quality"))
            val incomingCallId = Uri.decode(backStackEntry.arguments?.getString("incomingCallId").orEmpty())

            val callVm: CallViewModel = viewModel(
                key = "call_${currentUserId}_${peerUid}_$incomingCallId",
                factory = viewModelFactory {
                    initializer {
                        val appInstance = checkNotNull(this[APPLICATION_KEY]) as SathiChatApp
                        CallViewModel(
                            appContext = appInstance,
                            currentUserId = currentUserId,
                            myName = account.displayName,
                            callRepo = AppModule.provideCallRepository(appInstance)
                        )
                    }
                }
            )

            LaunchedEffect(Unit) {
                if (incomingCallId != "none" && incomingCallId.isNotBlank()) {
                    callVm.joinIncomingCall(incomingCallId, autoAccept = true)
                } else {
                    callVm.startOutgoingCall(peerUid, peerName, callType, quality)
                }
            }

            if (callType == CallType.AUDIO) {
                AudioCallScreen(
                    peerName = peerName,
                    viewModel = callVm,
                    onEndCall = { navController.popBackStack() }
                )
            } else {
                VideoCallScreen(
                    peerName = peerName,
                    viewModel = callVm,
                    onEndCall = { navController.popBackStack() }
                )
            }
        }

        composable(Routes.PROFILE) {
            ProfileScreen(
                account = account,
                fingerprint = sessionViewModel.getSafetyKeyFingerprint(),
                themeMode = themeMode,
                onSetThemeMode = sessionViewModel::setThemeMode,
                onOpenPrivacySettings = { navController.navigate(Routes.PRIVACY) },
                onOpenNotificationSettings = { navController.navigate(Routes.NOTIFICATIONS) },
                onOpenDeviceSettings = { navController.navigate(Routes.DEVICE_SETTINGS) },
                onBack = { navController.popBackStack() }
            )
        }

        composable(Routes.PRIVACY) {
            PrivacySettingsScreen(
                account = account,
                onUpdate = { receipts, lastSeen, policy, captureDel, bio ->
                    sessionViewModel.updateSettings(
                        account = account,
                        readReceiptsEnabled = receipts,
                        showLastSeen = lastSeen,
                        deletionPolicy = policy,
                        screenshotAlertDelete = captureDel,
                        biometricLockEnabled = bio
                    )
                },
                onBack = { navController.popBackStack() }
            )
        }

        composable(Routes.NOTIFICATIONS) {
            NotificationSettingsScreen(
                account = account,
                onUpdate = { notifOn, previewOn ->
                    sessionViewModel.updateSettings(
                        account = account,
                        notificationsEnabled = notifOn,
                        notificationPreviewEnabled = previewOn
                    )
                },
                onBack = { navController.popBackStack() }
            )
        }

        composable(Routes.DEVICE_SETTINGS) {
            val settingsStatus by sessionViewModel.actionMessage.collectAsStateWithLifecycle()
            val settingsError by sessionViewModel.isActionError.collectAsStateWithLifecycle()
            AccountDeviceSettingsScreen(
                account = account,
                localDeviceId = localDeviceId,
                isBusy = isBusy,
                statusMessage = settingsStatus,
                isErrorStatus = settingsError,
                onSendEmailVerification = { sessionViewModel.sendEmailVerificationLink(account.email) },
                onRefreshEmailStatus = { sessionViewModel.refreshEmailVerification(account.email) },
                onSecureLogout = onSecureLogout,
                onBack = { navController.popBackStack() }
            )
        }
    }

    // Pre-call manual video quality selector dialog
    val target = pendingVideoCallTarget
    if (target != null) {
        val capabilities = remember(context) { CameraCapabilityChecker.inspectDeviceCapabilities(context) }
        var chosen by remember {
            mutableStateOf(
                capabilities.firstOrNull { it.isSupported }?.option ?: VideoQualityOption.HD_700P
            )
        }

        AlertDialog(
            onDismissRequest = { pendingVideoCallTarget = null },
            title = { Text("Select Video Call Quality") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Choose your minimum target video resolution before calling ${target.second}. " +
                            "Sathi Chat never silently lowers quality below your choice:",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    capabilities.forEach { info ->
                        val selected = chosen == info.option
                        Surface(
                            color = if (selected) MintGreen.copy(alpha = 0.16f) else NavyElevated,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(
                                    width = if (selected) 1.5.dp else 1.dp,
                                    color = if (selected) MintGreen else Color.Transparent,
                                    shape = RoundedCornerShape(12.dp)
                                )
                                .clickable(enabled = info.isSupported) { chosen = info.option }
                                .testTag("precall_quality_${info.option.wireValue}")
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(
                                    text = info.option.label,
                                    color = if (info.isSupported) TextPrimaryDark else TextSecondaryDark,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = info.reason,
                                    color = if (info.isSupported) MintGreen else ErrorCrimson,
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingVideoCallTarget = null
                        navController.navigate(
                            Routes.call(target.first, target.second, CallType.VIDEO, chosen)
                        )
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MintGreen, contentColor = NavyBackground),
                    modifier = Modifier.testTag("precall_start_video_button")
                ) {
                    Text("Start Video Call", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingVideoCallTarget = null }) { Text("Cancel") }
            }
        )
    }
}
