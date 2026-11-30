package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.VideoFile
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.data.model.DecryptedMessageUi
import com.example.data.model.DirectoryEntry
import com.example.data.model.MessageType
import com.example.data.model.UiState
import com.example.security.SecureScreenEffect
import com.example.ui.components.MessageTickIndicator
import com.example.ui.components.PresenceDot
import com.example.ui.components.UserAvatarCircle
import com.example.ui.theme.MintGreen
import com.example.ui.theme.NavyBackground
import com.example.ui.theme.NavyElevated
import com.example.ui.theme.NavySentBubble
import com.example.ui.theme.NavySurface
import com.example.ui.theme.NavySurfaceVariant
import com.example.ui.theme.TextPrimaryDark
import com.example.ui.theme.TextSecondaryDark
import com.example.ui.theme.WarningAmber
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.launch

// --- 7. INDIVIDUAL CHAT SCREEN ---
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    peerName: String,
    peerPresence: DirectoryEntry?,
    messagesState: UiState<List<DecryptedMessageUi>>,
    fiveSecRemaining: Int?,
    captureWarning: String?,
    statusBanner: String?,
    isSending: Boolean,
    safetyFingerprint: String,
    onBack: () -> Unit,
    onSendMessage: (String) -> Unit,
    onSendMediaUri: (android.net.Uri, String?) -> Unit,
    onSendCapturedPhoto: (File) -> Unit,
    onOpenMediaViewer: (DecryptedMessageUi) -> Unit,
    onOpenDocumentViewer: (DecryptedMessageUi) -> Unit,
    onAudioCall: () -> Unit,
    onVideoCall: () -> Unit,
    onCaptureDetected: (String) -> Unit,
    onDismissWarnings: () -> Unit,
    onWipeChat: () -> Unit,
    onLeaveChat: () -> Unit
) {
    val context = LocalContext.current
    var draft by rememberSaveable { mutableStateOf("") }
    var showAttachTray by remember { mutableStateOf(false) }
    var showSafetyDialog by remember { mutableStateOf(false) }
    var showCameraCapture by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()

    // Apply FLAG_SECURE & Android 14/15 capture detection while viewing secret chat
    SecureScreenEffect(enabled = true, onCaptureDetected = onCaptureDetected)

    DisposableEffect(Unit) {
        onDispose { onLeaveChat() }
    }

    BackHandler {
        if (showCameraCapture) {
            showCameraCapture = false
        } else {
            onBack()
        }
    }

    if (showCameraCapture) {
        InAppCameraCaptureScreen(
            onPhotoCaptured = { file ->
                showCameraCapture = false
                onSendCapturedPhoto(file)
            },
            onCancel = { showCameraCapture = false }
        )
        return
    }

    val photoVideoPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            onSendMediaUri(uri, null)
            showAttachTray = false
        }
    }

    val docPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            onSendMediaUri(uri, "DOCUMENT")
            showAttachTray = false
        }
    }

    val cameraPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            showAttachTray = false
            showCameraCapture = true
        }
    }

    val messageCount = (messagesState as? UiState.Success)?.data?.size ?: 0
    LaunchedEffect(messageCount) {
        if (messageCount > 0) {
            listState.animateScrollToItem(messageCount - 1)
        }
    }

    val isOnline = peerPresence?.online ?: false
    val lastSeenLabel = remember(peerPresence) {
        when {
            peerPresence == null -> "Offline"
            peerPresence.online -> "Online"
            peerPresence.showLastSeen && peerPresence.lastSeen != null -> {
                val fmt = SimpleDateFormat("MMM d, HH:mm", Locale.getDefault())
                "Last seen ${fmt.format(peerPresence.lastSeen.toDate())}"
            }
            else -> "Offline"
        }
    }

    Scaffold(
        containerColor = NavyBackground,
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("chat_back_button")) {
                        Icon(
                            Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back",
                            tint = TextPrimaryDark
                        )
                    }
                },
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.clickable { showSafetyDialog = true }
                    ) {
                        UserAvatarCircle(name = peerName, online = isOnline, size = 38.dp)
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(
                                text = peerName,
                                color = TextPrimaryDark,
                                style = MaterialTheme.typography.titleMedium
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                PresenceDot(online = isOnline, size = 8.dp)
                                Spacer(Modifier.width(5.dp))
                                Text(
                                    text = lastSeenLabel,
                                    color = TextSecondaryDark,
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                        }
                    }
                },
                actions = {
                    IconButton(
                        onClick = onAudioCall,
                        modifier = Modifier.testTag("chat_audio_call_button")
                    ) {
                        Icon(Icons.Rounded.Call, contentDescription = "Audio Call", tint = MintGreen)
                    }
                    IconButton(
                        onClick = onVideoCall,
                        modifier = Modifier.testTag("chat_video_call_button")
                    ) {
                        Icon(Icons.Rounded.Videocam, contentDescription = "Video Call", tint = MintGreen)
                    }
                    IconButton(
                        onClick = { showSafetyDialog = true },
                        modifier = Modifier.testTag("chat_security_info_button")
                    ) {
                        Icon(Icons.Rounded.Security, contentDescription = "Encryption Info", tint = MintGreen)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = NavySurface)
            )
        },
        bottomBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(NavySurface)
                    .navigationBarsPadding()
                    .imePadding()
            ) {
                AnimatedVisibility(visible = showAttachTray) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        AttachmentActionPill(
                            icon = Icons.Rounded.PhotoLibrary,
                            label = "Gallery",
                            testTag = "attach_gallery_button"
                        ) {
                            photoVideoPicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                            )
                        }
                        AttachmentActionPill(
                            icon = Icons.Rounded.CameraAlt,
                            label = "Camera",
                            testTag = "attach_camera_button"
                        ) {
                            val granted = ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.CAMERA
                            ) == PackageManager.PERMISSION_GRANTED
                            if (granted) {
                                showAttachTray = false
                                showCameraCapture = true
                            } else {
                                cameraPermLauncher.launch(Manifest.permission.CAMERA)
                            }
                        }
                        AttachmentActionPill(
                            icon = Icons.Rounded.Description,
                            label = "PDF / Doc",
                            testTag = "attach_doc_button"
                        ) {
                            docPicker.launch(arrayOf("application/pdf", "text/*", "application/*"))
                        }
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = { showAttachTray = !showAttachTray },
                        modifier = Modifier.testTag("chat_attach_toggle")
                    ) {
                        Icon(Icons.Rounded.AttachFile, contentDescription = "Attach file", tint = MintGreen)
                    }

                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it },
                        placeholder = { Text("Encrypted message...", color = TextSecondaryDark) },
                        maxLines = 4,
                        shape = RoundedCornerShape(22.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = TextPrimaryDark,
                            unfocusedTextColor = TextPrimaryDark,
                            focusedBorderColor = MintGreen,
                            unfocusedBorderColor = NavyElevated,
                            focusedContainerColor = NavySurfaceVariant,
                            unfocusedContainerColor = NavySurfaceVariant
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("chat_message_input")
                    )

                    Spacer(Modifier.width(8.dp))

                    IconButton(
                        onClick = {
                            val msg = draft
                            draft = ""
                            onSendMessage(msg)
                        },
                        enabled = !isSending && draft.isNotBlank(),
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(if (draft.isNotBlank()) MintGreen else NavyElevated)
                            .testTag("chat_send_button")
                    ) {
                        if (isSending) {
                            CircularProgressIndicator(Modifier.size(20.dp), color = NavyBackground, strokeWidth = 2.dp)
                        } else {
                            Icon(
                                Icons.AutoMirrored.Rounded.Send,
                                contentDescription = "Send encrypted message",
                                tint = if (draft.isNotBlank()) NavyBackground else TextSecondaryDark
                            )
                        }
                    }
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            if (fiveSecRemaining != null) {
                Surface(
                    color = MintGreen.copy(alpha = 0.16f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.Timer, contentDescription = null, tint = MintGreen, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "5s First Greeting Rule: Auto-deletes in ${fiveSecRemaining}s if $peerName does not reply.",
                            color = MintGreen,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            }

            if (!captureWarning.isNullOrBlank()) {
                Surface(
                    color = WarningAmber.copy(alpha = 0.2f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(modifier = Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Warning, contentDescription = null, tint = WarningAmber)
                            Spacer(Modifier.width(8.dp))
                            Text(captureWarning, color = TextPrimaryDark, style = MaterialTheme.typography.bodyMedium)
                        }
                        TextButton(onClick = onDismissWarnings) { Text("OK", color = MintGreen) }
                    }
                }
            }

            if (!statusBanner.isNullOrBlank()) {
                Surface(
                    color = NavyElevated,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(statusBanner, color = TextPrimaryDark, modifier = Modifier.weight(1f))
                        TextButton(onClick = onDismissWarnings) { Text("Dismiss", color = MintGreen) }
                    }
                }
            }

            when (messagesState) {
                UiState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = MintGreen)
                }
                is UiState.Error -> Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    Text(messagesState.message, color = MaterialTheme.colorScheme.error)
                }
                is UiState.Success -> {
                    if (messagesState.data.isEmpty()) {
                        Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(Icons.Rounded.Lock, contentDescription = null, tint = MintGreen, modifier = Modifier.size(40.dp))
                                Spacer(Modifier.height(10.dp))
                                Text(
                                    text = "Secret E2EE Conversation with $peerName",
                                    color = TextPrimaryDark,
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = "Messages are encrypted with ECDH + AES-256-GCM before leaving your phone. " +
                                        "Screen protection (FLAG_SECURE) is active. Sending 'Hi' or 'Hello' first requires a reply within 5 seconds.",
                                    color = TextSecondaryDark,
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                        }
                    } else {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(messagesState.data, key = { it.id }) { msg ->
                                MessageBubble(
                                    message = msg,
                                    onOpenMedia = { onOpenMediaViewer(msg) },
                                    onOpenDoc = { onOpenDocumentViewer(msg) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showSafetyDialog) {
        AlertDialog(
            onDismissRequest = { showSafetyDialog = false },
            title = { Text("Secret Chat Security") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("E2EE Safety Fingerprint (ECDH P-256 + HKDF + AES-256-GCM):")
                    Surface(
                        color = NavySurfaceVariant,
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text(
                            text = safetyFingerprint,
                            color = MintGreen,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                    Text(
                        "• Screen capture protection is enabled (FLAG_SECURE + capture detection).\n" +
                            "• Platform limitation: external cameras or rooted OS hooks cannot be blocked by software.\n" +
                            "• Ordinary message sharing/forwarding is disabled.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            },
            confirmButton = {
                Button(onClick = { showSafetyDialog = false }) { Text("Done") }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showSafetyDialog = false
                        onWipeChat()
                    }
                ) {
                    Icon(Icons.Rounded.DeleteSweep, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text("Wipe Both Devices")
                }
            }
        )
    }
}

@Composable
private fun AttachmentActionPill(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    testTag: String,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .testTag(testTag)
    ) {
        Box(
            modifier = Modifier
                .size(46.dp)
                .clip(CircleShape)
                .background(MintGreen.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = label, tint = MintGreen)
        }
        Spacer(Modifier.height(4.dp))
        Text(label, color = TextPrimaryDark, style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun MessageBubble(
    message: DecryptedMessageUi,
    onOpenMedia: () -> Unit,
    onOpenDoc: () -> Unit
) {
    val alignment = if (message.isMine) Alignment.End else Alignment.Start
    val bubbleColor = if (message.isMine) NavySentBubble else NavySurfaceVariant
    val borderColor = if (message.isMine) MintGreen.copy(alpha = 0.4f) else NavyElevated
    val timeText = remember(message.createdAt) {
        val dt = message.createdAt?.toDate() ?: Date()
        SimpleDateFormat("HH:mm", Locale.getDefault()).format(dt)
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = alignment
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 310.dp)
                .clip(
                    RoundedCornerShape(
                        topStart = 18.dp,
                        topEnd = 18.dp,
                        bottomStart = if (message.isMine) 18.dp else 4.dp,
                        bottomEnd = if (message.isMine) 4.dp else 18.dp
                    )
                )
                .background(bubbleColor)
                .border(1.dp, borderColor, RoundedCornerShape(18.dp))
                .clickable(enabled = message.messageType != MessageType.TEXT) {
                    if (message.messageType == MessageType.DOCUMENT) onOpenDoc() else onOpenMedia()
                }
                .padding(horizontal = 14.dp, vertical = 10.dp)
                .testTag("message_bubble_${message.id}")
        ) {
            when (message.messageType) {
                MessageType.TEXT -> {
                    Text(
                        text = message.textContent,
                        color = TextPrimaryDark,
                        style = MaterialTheme.typography.bodyLarge
                    )
                }
                MessageType.IMAGE -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Image, contentDescription = null, tint = MintGreen)
                        Spacer(Modifier.width(8.dp))
                        Column {
                            Text("Encrypted Photo", color = MintGreen, fontWeight = FontWeight.Bold)
                            Text(
                                text = "${message.mediaFileName ?: "photo.jpg"} • Tap to view securely",
                                color = TextSecondaryDark,
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                }
                MessageType.VIDEO -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.VideoFile, contentDescription = null, tint = MintGreen)
                        Spacer(Modifier.width(8.dp))
                        Column {
                            Text("Encrypted Video", color = MintGreen, fontWeight = FontWeight.Bold)
                            Text(
                                text = "${message.mediaFileName ?: "video.mp4"} • Tap to play in-app",
                                color = TextSecondaryDark,
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                }
                MessageType.DOCUMENT -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Description, contentDescription = null, tint = MintGreen)
                        Spacer(Modifier.width(8.dp))
                        Column {
                            Text("Encrypted Document", color = MintGreen, fontWeight = FontWeight.Bold)
                            Text(
                                text = "${message.mediaFileName ?: "document.pdf"} • Tap to open",
                                color = TextSecondaryDark,
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(4.dp))
            Row(
                modifier = Modifier.align(Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                if (message.greetingFiveSecRule) {
                    Text("5s", color = MintGreen, style = MaterialTheme.typography.labelSmall)
                }
                Text(
                    text = timeText,
                    color = TextSecondaryDark,
                    style = MaterialTheme.typography.labelSmall
                )
                if (message.isMine) {
                    MessageTickIndicator(status = message.status)
                }
            }
        }
    }
}
