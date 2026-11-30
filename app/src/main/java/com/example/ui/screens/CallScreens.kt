package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.VideocamOff
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.model.VideoQualityOption
import com.example.security.SecureScreenEffect
import com.example.ui.components.E2eeShieldPill
import com.example.ui.components.UserAvatarCircle
import com.example.ui.theme.ErrorCrimson
import com.example.ui.theme.MintGreen
import com.example.ui.theme.NavyBackground
import com.example.ui.theme.NavyElevated
import com.example.ui.theme.NavySurface
import com.example.ui.theme.TextPrimaryDark
import com.example.ui.theme.TextSecondaryDark
import com.example.ui.theme.WarningAmber
import com.example.ui.viewmodel.CallViewModel
import org.webrtc.SurfaceViewRenderer

// --- 10. AUDIO CALL SCREEN ---
@Composable
fun AudioCallScreen(
    peerName: String,
    viewModel: CallViewModel,
    onEndCall: () -> Unit
) {
    val context = LocalContext.current
    val connectionState by viewModel.connectionState.collectAsStateWithLifecycle()
    val callSession by viewModel.callSession.collectAsStateWithLifecycle()
    val durationSec by viewModel.durationSeconds.collectAsStateWithLifecycle()
    val isMuted by viewModel.isMuted.collectAsStateWithLifecycle()
    val isSpeaker by viewModel.isSpeakerOn.collectAsStateWithLifecycle()

    val audioPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    LaunchedEffect(Unit) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            audioPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    SecureScreenEffect(enabled = true)
    BackHandler { viewModel.endCall(onEndCall) }

    val formattedDuration = remember(durationSec) {
        "%02d:%02d".format(durationSec / 60, durationSec % 60)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(NavyBackground)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.height(16.dp))
            E2eeShieldPill(label = "Encrypted WebRTC Audio")
            Spacer(Modifier.height(36.dp))
            UserAvatarCircle(name = peerName, online = true, size = 110.dp)
            Spacer(Modifier.height(20.dp))
            Text(peerName, color = TextPrimaryDark, style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(6.dp))
            Text(
                text = callSession?.status?.takeIf { it != "ACCEPTED" } ?: connectionState,
                color = MintGreen,
                style = MaterialTheme.typography.bodyLarge
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = formattedDuration,
                color = TextSecondaryDark,
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.testTag("audio_call_duration")
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 24.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            CallControlCircle(
                icon = if (isMuted) Icons.Rounded.MicOff else Icons.Rounded.Mic,
                label = if (isMuted) "Unmute" else "Mute",
                active = isMuted,
                testTag = "audio_mute_button",
                onClick = viewModel::toggleMic
            )
            CallControlCircle(
                icon = if (isSpeaker) Icons.AutoMirrored.Rounded.VolumeUp else Icons.AutoMirrored.Rounded.VolumeOff,
                label = if (isSpeaker) "Speaker On" else "Earpiece",
                active = isSpeaker,
                testTag = "audio_speaker_button",
                onClick = viewModel::toggleSpeaker
            )
            CallControlCircle(
                icon = Icons.Rounded.CallEnd,
                label = "End Call",
                active = true,
                containerColor = ErrorCrimson,
                iconTint = Color.White,
                testTag = "audio_end_call_button",
                onClick = { viewModel.endCall(onEndCall) }
            )
        }
    }
}

// --- 11. VIDEO CALL SCREEN (with Manual 4K / 1000p / 700p Quality Selector) ---
@Composable
fun VideoCallScreen(
    peerName: String,
    viewModel: CallViewModel,
    onEndCall: () -> Unit
) {
    val context = LocalContext.current
    val connectionState by viewModel.connectionState.collectAsStateWithLifecycle()
    val callSession by viewModel.callSession.collectAsStateWithLifecycle()
    val durationSec by viewModel.durationSeconds.collectAsStateWithLifecycle()
    val isMuted by viewModel.isMuted.collectAsStateWithLifecycle()
    val isSpeaker by viewModel.isSpeakerOn.collectAsStateWithLifecycle()
    val isCameraOn by viewModel.isCameraOn.collectAsStateWithLifecycle()
    val selectedQuality by viewModel.selectedQuality.collectAsStateWithLifecycle()
    val activeResolution by viewModel.activeResolutionText.collectAsStateWithLifecycle()
    val qualityWarning by viewModel.qualityWarning.collectAsStateWithLifecycle()

    var showQualityDialog by remember { mutableStateOf(false) }

    val permsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { }

    LaunchedEffect(Unit) {
        val needed = listOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
            .filter { ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED }
        if (needed.isNotEmpty()) {
            permsLauncher.launch(needed.toTypedArray())
        }
    }

    SecureScreenEffect(enabled = true)
    BackHandler { viewModel.endCall(onEndCall) }

    val formattedDuration = remember(durationSec) {
        "%02d:%02d".format(durationSec / 60, durationSec % 60)
    }

    Box(modifier = Modifier.fillMaxSize().background(NavyBackground)) {
        // Remote full-screen WebRTC video feed
        AndroidView(
            factory = { ctx ->
                SurfaceViewRenderer(ctx).also { renderer ->
                    viewModel.attachRemoteRenderer(renderer)
                }
            },
            modifier = Modifier.fillMaxSize()
        )

        // Top HUD: Peer name, Duration, Active Resolution & Quality Selector Button
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(peerName, color = TextPrimaryDark, style = MaterialTheme.typography.titleLarge)
                    Text(
                        text = "${callSession?.status ?: connectionState} • $formattedDuration",
                        color = MintGreen,
                        style = MaterialTheme.typography.labelSmall
                    )
                }

                // Current Resolution & Manual Selector Pill
                Surface(
                    color = NavySurface.copy(alpha = 0.88f),
                    shape = RoundedCornerShape(50),
                    modifier = Modifier
                        .border(1.dp, MintGreen.copy(alpha = 0.6f), RoundedCornerShape(50))
                        .clickable { showQualityDialog = true }
                        .testTag("video_quality_selector_button")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.HighQuality, contentDescription = "Video Quality", tint = MintGreen, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = activeResolution,
                            color = TextPrimaryDark,
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
            }

            if (!qualityWarning.isNullOrBlank()) {
                Spacer(Modifier.height(10.dp))
                Surface(
                    color = WarningAmber.copy(alpha = 0.94f),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showQualityDialog = true }
                        .testTag("video_quality_warning_banner")
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.Warning, contentDescription = null, tint = NavyBackground)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = qualityWarning!!,
                            color = NavyBackground,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }

        // Local picture-in-picture preview
        if (isCameraOn) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 110.dp, end = 16.dp)
                    .size(width = 110.dp, height = 160.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .border(1.5.dp, MintGreen, RoundedCornerShape(16.dp))
            ) {
                AndroidView(
                    factory = { ctx ->
                        SurfaceViewRenderer(ctx).also { renderer ->
                            viewModel.attachLocalRenderer(renderer)
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        // Bottom Controls Bar
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(NavySurface.copy(alpha = 0.88f))
                .navigationBarsPadding()
                .padding(vertical = 16.dp, horizontal = 10.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            CallControlCircle(
                icon = if (isMuted) Icons.Rounded.MicOff else Icons.Rounded.Mic,
                label = "Mic",
                active = isMuted,
                testTag = "video_mute_button",
                onClick = viewModel::toggleMic
            )
            CallControlCircle(
                icon = if (isSpeaker) Icons.AutoMirrored.Rounded.VolumeUp else Icons.AutoMirrored.Rounded.VolumeOff,
                label = "Speaker",
                active = isSpeaker,
                testTag = "video_speaker_button",
                onClick = viewModel::toggleSpeaker
            )
            CallControlCircle(
                icon = if (isCameraOn) Icons.Rounded.Videocam else Icons.Rounded.VideocamOff,
                label = "Cam",
                active = !isCameraOn,
                testTag = "video_camera_toggle_button",
                onClick = viewModel::toggleCamera
            )
            CallControlCircle(
                icon = Icons.Rounded.Cameraswitch,
                label = "Flip",
                active = false,
                testTag = "video_switch_camera_button",
                onClick = viewModel::switchCamera
            )
            CallControlCircle(
                icon = Icons.Rounded.CallEnd,
                label = "End",
                active = true,
                containerColor = ErrorCrimson,
                iconTint = Color.White,
                testTag = "video_end_call_button",
                onClick = { viewModel.endCall(onEndCall) }
            )
        }
    }

    if (showQualityDialog) {
        AlertDialog(
            onDismissRequest = { showQualityDialog = false },
            title = { Text("Manual Video Quality") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Sathi Chat maintains your chosen resolution target and never silently lowers quality. " +
                            "Only hardware-capable options can run reliably on this device:",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    viewModel.qualityCapabilities.forEach { info ->
                        val isSelected = selectedQuality == info.option
                        Surface(
                            color = if (isSelected) MintGreen.copy(alpha = 0.16f) else NavyElevated,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(
                                    width = if (isSelected) 1.5.dp else 1.dp,
                                    color = if (isSelected) MintGreen else Color.Transparent,
                                    shape = RoundedCornerShape(12.dp)
                                )
                                .clickable(enabled = info.isSupported) {
                                    viewModel.selectManualVideoQuality(info.option)
                                    showQualityDialog = false
                                }
                                .testTag("quality_option_${info.option.wireValue}")
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(
                                    text = "${info.option.label} ${if (isSelected) "• Selected" else ""}",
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
                TextButton(onClick = { showQualityDialog = false }) { Text("Close") }
            }
        )
    }
}

@Composable
private fun CallControlCircle(
    icon: ImageVector,
    label: String,
    active: Boolean,
    testTag: String,
    containerColor: Color = if (active) MintGreen else NavyElevated,
    iconTint: Color = if (active) NavyBackground else TextPrimaryDark,
    onClick: () -> Unit
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        IconButton(
            onClick = onClick,
            modifier = Modifier
                .size(52.dp)
                .clip(CircleShape)
                .background(containerColor)
                .testTag(testTag)
        ) {
            Icon(icon, contentDescription = label, tint = iconTint)
        }
        Spacer(Modifier.height(4.dp))
        Text(label, color = TextSecondaryDark, style = MaterialTheme.typography.labelSmall)
    }
}
