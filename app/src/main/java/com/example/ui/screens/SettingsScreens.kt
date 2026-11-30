package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.data.local.DeletionPolicy
import com.example.data.local.ThemeMode
import com.example.data.model.UserAccount
import com.example.ui.components.E2eeShieldPill
import com.example.ui.components.UserAvatarCircle
import com.example.ui.theme.ErrorCrimson
import com.example.ui.theme.MintGreen
import com.example.ui.theme.NavyBackground

// --- 12. USER PROFILE SCREEN ---
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileScreen(
    account: UserAccount,
    fingerprint: String,
    themeMode: ThemeMode,
    onSetThemeMode: (ThemeMode) -> Unit,
    onOpenPrivacySettings: () -> Unit,
    onOpenNotificationSettings: () -> Unit,
    onOpenDeviceSettings: () -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Profile & Controls") },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("profile_back_button")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(22.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 600.dp)
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    UserAvatarCircle(name = account.displayName, online = true, size = 76.dp)
                    Text(account.displayName, style = MaterialTheme.typography.headlineMedium)
                    Text(
                        text = "${account.phoneNumber} • ${account.email}",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    E2eeShieldPill(label = "Key ID: ${fingerprint.take(19)}")
                }
            }

            // Theme Mode Card
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 600.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Palette, contentDescription = null, tint = MintGreen)
                        Spacer(Modifier.width(8.dp))
                        Text("Brand Theme", style = MaterialTheme.typography.titleMedium)
                    }
                    ThemeMode.entries.forEach { mode ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSetThemeMode(mode) }
                                .padding(vertical = 4.dp)
                        ) {
                            RadioButton(
                                selected = themeMode == mode,
                                onClick = { onSetThemeMode(mode) }
                            )
                            Text(mode.label)
                        }
                    }
                }
            }

            SettingsNavRow(
                icon = Icons.Rounded.Security,
                title = "Privacy & Security Settings",
                subtitle = "Read receipts, Last Seen, auto-deletion rules, screen protection, fingerprint lock",
                testTag = "nav_privacy_settings",
                onClick = onOpenPrivacySettings
            )
            SettingsNavRow(
                icon = Icons.Rounded.Notifications,
                title = "Notification Settings",
                subtitle = "Incoming messages, call alerts, hidden secret previews",
                testTag = "nav_notification_settings",
                onClick = onOpenNotificationSettings
            )
            SettingsNavRow(
                icon = Icons.Rounded.Devices,
                title = "Account & Device Settings",
                subtitle = "Active single phone (${account.activeDeviceName}), verification & secure logout",
                testTag = "nav_device_settings",
                onClick = onOpenDeviceSettings
            )
        }
    }
}

@Composable
private fun SettingsNavRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    testTag: String,
    onClick: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 600.dp)
            .clickable(onClick = onClick)
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, contentDescription = null, tint = MintGreen, modifier = Modifier.size(28.dp))
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            }
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null)
        }
    }
}

// --- 13. PRIVACY AND SECURITY SETTINGS SCREEN ---
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PrivacySettingsScreen(
    account: UserAccount,
    onUpdate: (
        readReceipts: Boolean,
        showLastSeen: Boolean,
        deletionPolicy: DeletionPolicy,
        screenshotDelete: Boolean,
        biometricLock: Boolean
    ) -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    val currentPolicy = DeletionPolicy.fromString(account.deletionPolicy)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Privacy & Security") },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("privacy_back_button")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            ToggleCard(
                title = "Read Receipts",
                subtitle = "When off, messages still deliver normally, but your read status stays hidden.",
                checked = account.readReceiptsEnabled,
                testTag = "toggle_read_receipts"
            ) { checked ->
                onUpdate(checked, account.showLastSeen, currentPolicy, account.screenshotAlertDelete, account.biometricLockEnabled)
            }

            ToggleCard(
                title = "Show Last Seen",
                subtitle = "Allow contacts to view when you were last online.",
                checked = account.showLastSeen,
                testTag = "toggle_last_seen"
            ) { checked ->
                onUpdate(account.readReceiptsEnabled, checked, currentPolicy, account.screenshotAlertDelete, account.biometricLockEnabled)
            }

            ToggleCard(
                title = "Fingerprint App Lock",
                subtitle = "Require fingerprint verification when opening Sathi Chat.",
                checked = account.biometricLockEnabled,
                testTag = "toggle_biometric_lock"
            ) { checked ->
                onUpdate(account.readReceiptsEnabled, account.showLastSeen, currentPolicy, account.screenshotAlertDelete, checked)
            }

            ToggleCard(
                title = "Auto-Delete on Capture Detection",
                subtitle = "Wipes active chat when Android detects a supported screenshot or screen recording event. " +
                    "Limitation: external cameras or modified OSes cannot be blocked.",
                checked = account.screenshotAlertDelete,
                testTag = "toggle_capture_delete"
            ) { checked ->
                onUpdate(account.readReceiptsEnabled, account.showLastSeen, currentPolicy, checked, account.biometricLockEnabled)
            }

            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(18.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Automatic Message Deletion Rule", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Leaving a chat, closing the app, and logging out are handled separately. " +
                            "Logout tombstones sync deletion to offline peers when they reconnect.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    DeletionPolicy.entries.forEach { policy ->
                        Row(
                            verticalAlignment = Alignment.Top,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onUpdate(
                                        account.readReceiptsEnabled,
                                        account.showLastSeen,
                                        policy,
                                        account.screenshotAlertDelete,
                                        account.biometricLockEnabled
                                    )
                                }
                                .padding(vertical = 4.dp)
                        ) {
                            RadioButton(
                                selected = currentPolicy == policy,
                                onClick = {
                                    onUpdate(
                                        account.readReceiptsEnabled,
                                        account.showLastSeen,
                                        policy,
                                        account.screenshotAlertDelete,
                                        account.biometricLockEnabled
                                    )
                                }
                            )
                            Column {
                                Text(policy.title, fontWeight = FontWeight.SemiBold)
                                Text(
                                    policy.description,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

// --- 14. NOTIFICATION SETTINGS SCREEN ---
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotificationSettingsScreen(
    account: UserAccount,
    onUpdate: (notificationsEnabled: Boolean, previewEnabled: Boolean) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    BackHandler(onBack = onBack)

    var hasPermission by remember {
        mutableStateOf(
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        )
    }

    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> hasPermission = granted }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Notification Settings") },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("notifications_back_button")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (!hasPermission && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Android Notification Permission Required", fontWeight = FontWeight.Bold)
                        Text("Grant notification access to receive incoming call and message alerts.")
                        Button(onClick = { permLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }) {
                            Text("Enable Permission")
                        }
                    }
                }
            }

            ToggleCard(
                title = "Enable Notifications",
                subtitle = "Receive alerts for incoming encrypted messages, audio calls, and video calls.",
                checked = account.notificationsEnabled,
                testTag = "toggle_notifications_enabled"
            ) { checked ->
                onUpdate(checked, account.notificationPreviewEnabled)
            }

            ToggleCard(
                title = "Show Message Content Preview",
                subtitle = "Off by default. Keep off so secret message text is never exposed on lock screens.",
                checked = account.notificationPreviewEnabled,
                testTag = "toggle_notification_preview"
            ) { checked ->
                onUpdate(account.notificationsEnabled, checked)
            }
        }
    }
}

// --- 15. ACCOUNT AND DEVICE SETTINGS SCREEN ---
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountDeviceSettingsScreen(
    account: UserAccount,
    localDeviceId: String,
    isBusy: Boolean,
    statusMessage: String? = null,
    isErrorStatus: Boolean = false,
    onSendEmailVerification: () -> Unit = {},
    onRefreshEmailStatus: () -> Unit = {},
    onSecureLogout: () -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Account & Device") },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("device_settings_back")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.PhoneAndroid, contentDescription = null, tint = MintGreen)
                        Spacer(Modifier.width(8.dp))
                        Text("Single Authorized Mobile Device", style = MaterialTheme.typography.titleMedium)
                    }
                    Text("Device: ${account.activeDeviceName}")
                    Text(
                        "Device ID: $localDeviceId",
                        color = MintGreen,
                        style = MaterialTheme.typography.labelSmall
                    )
                    Text(
                        "QR-code device linking and desktop companion sessions are permanently disabled for maximum privacy.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }

            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.VerifiedUser, contentDescription = null, tint = MintGreen)
                        Spacer(Modifier.width(8.dp))
                        Text("Verified Identities", style = MaterialTheme.typography.titleMedium)
                    }
                    Text("Mobile Phone: ${account.phoneNumber} (${if (account.phoneVerified) "Verified" else "Pending"})")
                    Text("Email: ${account.email} (${if (account.emailVerified) "Verified" else "Pending"})")
                    if (!account.emailVerified) {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedButton(
                                onClick = onSendEmailVerification,
                                enabled = !isBusy,
                                modifier = Modifier.testTag("settings_send_email_link_button")
                            ) {
                                Text("Send Email Link")
                            }
                            Button(
                                onClick = onRefreshEmailStatus,
                                enabled = !isBusy,
                                modifier = Modifier.testTag("settings_refresh_email_button")
                            ) {
                                Text("Refresh Status")
                            }
                        }
                    }
                    if (!statusMessage.isNullOrBlank()) {
                        Text(
                            text = statusMessage,
                            color = if (isErrorStatus) ErrorCrimson else MintGreen,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            }

            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = RoundedCornerShape(14.dp)
            ) {
                Text(
                    text = "Secure Logout removes active chat messages & shared files on both devices (via offline tombstones if peer is offline). " +
                        "Note: Data already photographed externally or exported outside the app cannot be recalled.",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(14.dp)
                )
            }

            Button(
                onClick = onSecureLogout,
                enabled = !isBusy,
                colors = ButtonDefaults.buttonColors(containerColor = ErrorCrimson, contentColor = MaterialTheme.colorScheme.onError),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .testTag("secure_logout_button")
            ) {
                Icon(Icons.AutoMirrored.Rounded.Logout, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Secure Logout & Wipe Session", fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun ToggleCard(
    title: String,
    subtitle: String,
    checked: Boolean,
    testTag: String,
    onCheckedChange: (Boolean) -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(2.dp))
                Text(subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            }
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                modifier = Modifier.testTag(testTag)
            )
        }
    }
}
