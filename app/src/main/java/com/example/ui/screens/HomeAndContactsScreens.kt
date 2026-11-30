package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.Contacts
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.PersonSearch
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.data.model.CallSession
import com.example.data.model.DirectoryEntry
import com.example.data.model.SyncedContact
import com.example.data.model.UiState
import com.example.ui.components.MessageTickIndicator
import com.example.ui.components.PresenceDot
import com.example.ui.components.SathiBrandWordmark
import com.example.ui.components.UserAvatarCircle
import com.example.ui.theme.ErrorCrimson
import com.example.ui.theme.MintGreen
import com.example.ui.theme.NavyBackground
import com.example.ui.theme.StatusOnlineGreen
import com.example.ui.viewmodel.ChatPreviewUi
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// --- 5. HOME SCREEN (Encrypted Conversations + Calls + Profile Tabs) ---
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    currentUserId: String,
    chatsState: UiState<List<ChatPreviewUi>>,
    calls: List<CallSession>,
    peerPresence: Map<String, DirectoryEntry>,
    onOpenChat: (peerUid: String, peerName: String, peerPub: String) -> Unit,
    onOpenContacts: () -> Unit,
    onOpenProfile: () -> Unit,
    onAcceptCall: (CallSession) -> Unit,
    onRejectCall: (CallSession) -> Unit
) {
    var selectedTab by rememberSaveable { mutableStateOf(0) }
    var search by rememberSaveable { mutableStateOf("") }

    val ringingCall = calls.firstOrNull {
        it.calleeId == currentUserId && it.status == "RINGING"
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { SathiBrandWordmark(fontSizeSp = 23f) },
                actions = {
                    IconButton(
                        onClick = onOpenContacts,
                        modifier = Modifier.testTag("home_contacts_button")
                    ) {
                        Icon(Icons.Rounded.Contacts, contentDescription = "Sathi Contacts")
                    }
                    IconButton(
                        onClick = onOpenProfile,
                        modifier = Modifier.testTag("home_profile_button")
                    ) {
                        Icon(Icons.Rounded.Settings, contentDescription = "Profile & Settings")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = onOpenContacts,
                containerColor = MintGreen,
                contentColor = NavyBackground,
                modifier = Modifier.testTag("home_plus_fab")
            ) {
                Icon(Icons.Rounded.Add, contentDescription = "Open Contacts")
            }
        },
        bottomBar = {
            NavigationBar(
                containerColor = MaterialTheme.colorScheme.surface,
                windowInsets = WindowInsets(0, 0, 0, 0)
            ) {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    icon = { Icon(Icons.AutoMirrored.Rounded.Chat, contentDescription = "Chats") },
                    label = { Text("Chats") },
                    modifier = Modifier.testTag("nav_chats_tab")
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    icon = { Icon(Icons.Rounded.Call, contentDescription = "Calls") },
                    label = { Text("Calls") },
                    modifier = Modifier.testTag("nav_calls_tab")
                )
                NavigationBarItem(
                    selected = false,
                    onClick = onOpenProfile,
                    icon = { Icon(Icons.Rounded.Settings, contentDescription = "Profile") },
                    label = { Text("Profile") },
                    modifier = Modifier.testTag("nav_profile_tab")
                )
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (ringingCall != null) {
                IncomingCallBanner(
                    call = ringingCall,
                    onAccept = { onAcceptCall(ringingCall) },
                    onReject = { onRejectCall(ringingCall) }
                )
            }

            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                placeholder = { Text("Search encrypted chats...") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 640.dp)
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .testTag("home_search_input")
            )

            if (selectedTab == 0) {
                when (chatsState) {
                    UiState.Loading -> {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(color = MintGreen)
                        }
                    }
                    is UiState.Error -> {
                        Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                            Text(chatsState.message, color = MaterialTheme.colorScheme.error)
                        }
                    }
                    is UiState.Success -> {
                        val filtered = chatsState.data.filter {
                            search.isBlank() || it.peerName.contains(search, ignoreCase = true)
                        }
                        if (filtered.isEmpty()) {
                            EmptyInboxCard(onOpenContacts = onOpenContacts)
                        } else {
                            LazyColumn(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .widthIn(max = 640.dp),
                                contentPadding = PaddingValues(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                items(filtered, key = { it.chat.id }) { item ->
                                    val presence = peerPresence[item.peerUid]
                                    ChatInboxRow(
                                        item = item,
                                        online = presence?.online ?: false,
                                        onClick = {
                                            onOpenChat(item.peerUid, item.peerName, item.peerPublicKey)
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                CallsHistoryList(
                    currentUserId = currentUserId,
                    calls = calls
                )
            }
        }
    }
}

@Composable
private fun IncomingCallBanner(
    call: CallSession,
    onAccept: () -> Unit,
    onReject: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Incoming ${call.callType.lowercase().replaceFirstChar { it.uppercase() }} Call",
                    color = MintGreen,
                    style = MaterialTheme.typography.labelSmall
                )
                Text(
                    text = call.callerName,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                IconButton(
                    onClick = onReject,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(ErrorCrimson)
                        .testTag("banner_reject_call")
                ) {
                    Icon(Icons.Rounded.CallEnd, contentDescription = "Reject call", tint = MaterialTheme.colorScheme.onError)
                }
                IconButton(
                    onClick = onAccept,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(StatusOnlineGreen)
                        .testTag("banner_accept_call")
                ) {
                    Icon(
                        if (call.callType == "VIDEO") Icons.Rounded.Videocam else Icons.Rounded.Call,
                        contentDescription = "Accept call",
                        tint = NavyBackground
                    )
                }
            }
        }
    }
}

@Composable
private fun ChatInboxRow(
    item: ChatPreviewUi,
    online: Boolean,
    onClick: () -> Unit
) {
    val timeText = remember(item.chat.updatedAt) {
        val dt = item.chat.updatedAt?.toDate() ?: Date()
        SimpleDateFormat("HH:mm", Locale.getDefault()).format(dt)
    }
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag("chat_row_${item.chat.id}")
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            UserAvatarCircle(name = item.peerName, online = online, size = 50.dp)
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = item.peerName,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = timeText,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.labelSmall
                    )
                }
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (item.isLastMine) {
                        MessageTickIndicator(status = item.lastStatus)
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(
                        text = item.decryptedPreview,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyInboxCard(onOpenContacts: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = Icons.Rounded.Lock,
            contentDescription = null,
            tint = MintGreen,
            modifier = Modifier.size(56.dp)
        )
        Spacer(Modifier.height(16.dp))
        Text("No active conversations", style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(8.dp))
        Text(
            text = "Tap + to open Sathi Contacts. Conversations are created only when the first message is sent or received.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium
        )
        Spacer(Modifier.height(20.dp))
        Button(
            onClick = onOpenContacts,
            colors = ButtonDefaults.buttonColors(containerColor = MintGreen, contentColor = NavyBackground),
            modifier = Modifier.testTag("empty_open_contacts_button")
        ) {
            Icon(Icons.Rounded.Add, contentDescription = null)
            Spacer(Modifier.width(6.dp))
            Text("Start Encrypted Chat", fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun CallsHistoryList(currentUserId: String, calls: List<CallSession>) {
    if (calls.isEmpty()) {
        Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
            Text(
                "No call history yet. Start an encrypted audio or video call from Contacts or Chat.",
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        return
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        items(calls, key = { it.id }) { call ->
            val peerName = if (call.callerId == currentUserId) call.calleeName else call.callerName
            val direction = if (call.callerId == currentUserId) "Outgoing" else "Incoming"
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            if (call.callType == "VIDEO") Icons.Rounded.Videocam else Icons.Rounded.Call,
                            contentDescription = null,
                            tint = MintGreen
                        )
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(peerName, style = MaterialTheme.typography.titleMedium)
                            Text(
                                "$direction • ${call.callType} (${call.requestedQuality}) • ${call.status}",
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

// --- 6. CONTACTS SCREEN (Phone Number Contact System) ---
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ContactsScreen(
    contactsState: UiState<List<SyncedContact>>,
    peerPresence: Map<String, DirectoryEntry>,
    isSyncing: Boolean,
    syncStatus: String?,
    onBack: () -> Unit,
    onSyncPhoneBook: () -> Unit,
    onAddByPhone: (String) -> Unit,
    onStartChat: (SyncedContact) -> Unit,
    onAudioCall: (SyncedContact) -> Unit,
    onVideoCall: (SyncedContact) -> Unit
) {
    val context = LocalContext.current
    var search by rememberSaveable { mutableStateOf("") }
    var showAddDialog by remember { mutableStateOf(false) }
    var phoneInput by rememberSaveable { mutableStateOf("") }

    val contactPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) onSyncPhoneBook()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Sathi Contacts") },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("contacts_back_button")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(
                        onClick = { showAddDialog = true },
                        modifier = Modifier.testTag("add_phone_contact_button")
                    ) {
                        Icon(Icons.Rounded.PersonAdd, contentDescription = "Find by Phone Number")
                    }
                    IconButton(
                        onClick = {
                            val granted = ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.READ_CONTACTS
                            ) == PackageManager.PERMISSION_GRANTED
                            if (granted) onSyncPhoneBook()
                            else contactPermLauncher.launch(Manifest.permission.READ_CONTACTS)
                        },
                        modifier = Modifier.testTag("sync_contacts_button")
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Sync Phone Contacts")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                placeholder = { Text("Search contacts...") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 640.dp)
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .testTag("contacts_search_input")
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 640.dp)
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        val granted = ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.READ_CONTACTS
                        ) == PackageManager.PERMISSION_GRANTED
                        if (granted) onSyncPhoneBook()
                        else contactPermLauncher.launch(Manifest.permission.READ_CONTACTS)
                    },
                    enabled = !isSyncing,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.Contacts, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Sync Phonebook")
                }
                Button(
                    onClick = { showAddDialog = true },
                    colors = ButtonDefaults.buttonColors(containerColor = MintGreen, contentColor = NavyBackground),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.PersonSearch, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Find by Number", fontWeight = FontWeight.Bold)
                }
            }

            if (isSyncing) {
                CircularProgressIndicator(color = MintGreen, modifier = Modifier.padding(12.dp))
            }

            if (!syncStatus.isNullOrBlank()) {
                Text(
                    text = syncStatus,
                    color = MintGreen,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                )
            }

            when (contactsState) {
                UiState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = MintGreen)
                }
                is UiState.Error -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(contactsState.message, color = MaterialTheme.colorScheme.error)
                }
                is UiState.Success -> {
                    val filtered = contactsState.data.filter {
                        search.isBlank() ||
                            it.displayName.contains(search, ignoreCase = true) ||
                            it.phoneMasked.contains(search, ignoreCase = true)
                    }
                    if (filtered.isEmpty()) {
                        Box(Modifier.fillMaxSize().padding(28.dp), contentAlignment = Alignment.Center) {
                            Text(
                                "No synced Sathi contacts yet. Sync your phonebook or look up a registered phone number. " +
                                    "Your contact list is never shared with other users.",
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxSize()
                                .widthIn(max = 640.dp),
                            contentPadding = PaddingValues(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(filtered, key = { it.contactUid }) { contact ->
                                val presence = peerPresence[contact.contactUid]
                                val isOnline = presence?.online ?: false
                                Card(
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                    shape = RoundedCornerShape(18.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onStartChat(contact) }
                                        .testTag("contact_card_${contact.contactUid}")
                                ) {
                                    Row(
                                        modifier = Modifier.padding(14.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        UserAvatarCircle(name = contact.displayName, online = isOnline)
                                        Spacer(Modifier.width(12.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Text(contact.displayName, style = MaterialTheme.typography.titleMedium)
                                                Spacer(Modifier.width(8.dp))
                                                PresenceDot(online = isOnline, size = 9.dp)
                                            }
                                            Text(
                                                text = "${contact.phoneMasked} • ${if (isOnline) "Online" else "Offline"}",
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                style = MaterialTheme.typography.bodyMedium
                                            )
                                        }
                                        IconButton(
                                            onClick = { onAudioCall(contact) },
                                            modifier = Modifier.testTag("contact_audio_call_${contact.contactUid}")
                                        ) {
                                            Icon(Icons.Rounded.Call, contentDescription = "Audio Call", tint = MintGreen)
                                        }
                                        IconButton(
                                            onClick = { onVideoCall(contact) },
                                            modifier = Modifier.testTag("contact_video_call_${contact.contactUid}")
                                        ) {
                                            Icon(Icons.Rounded.Videocam, contentDescription = "Video Call", tint = MintGreen)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        AlertDialog(
            onDismissRequest = { showAddDialog = false },
            title = { Text("Find Registered User") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Enter a registered mobile phone number with country code. Only a SHA-256 hash is queried.")
                    OutlinedTextField(
                        value = phoneInput,
                        onValueChange = { phoneInput = it },
                        label = { Text("Phone (e.g. +15551234567)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        singleLine = true,
                        modifier = Modifier.testTag("find_phone_dialog_input")
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onAddByPhone(phoneInput)
                        showAddDialog = false
                    },
                    modifier = Modifier.testTag("find_phone_dialog_confirm")
                ) {
                    Text("Lookup")
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddDialog = false }) { Text("Cancel") }
            }
        )
    }
}
