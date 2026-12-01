package com.leaftalk.app.features.settings

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.HelpOutline
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Policy
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.Security
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.leaftalk.app.R
import com.leaftalk.app.core.network.NetworkStatus
import com.leaftalk.app.core.network.TurnSettings
import com.leaftalk.app.core.ui.theme.EmeraldGreen
import com.leaftalk.app.data.models.AppThemeMode
import com.leaftalk.app.data.models.BlockedUser
import com.leaftalk.app.data.models.UiState
import com.leaftalk.app.data.models.UserPrivateProfile

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    profile: UserPrivateProfile,
    currentThemeMode: AppThemeMode,
    networkStatus: NetworkStatus,
    turnSettings: TurnSettings,
    blockedUsersState: UiState<List<BlockedUser>>,
    onBack: () -> Unit,
    onEditProfile: () -> Unit,
    onThemeChange: (AppThemeMode) -> Unit,
    onUpdatePrivacyAndNotifications: (allowCallsFromAnyone: Boolean?, notificationsEnabled: Boolean?) -> Unit,
    onSaveTurnSettings: (TurnSettings) -> Unit,
    onUnblockUser: (String) -> Unit,
    onDeleteAccount: () -> Unit,
    onLogout: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    var micGranted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
    }
    var cameraGranted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    var notifGranted by remember {
        mutableStateOf(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            } else true
        )
    }

    val permLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        results[Manifest.permission.RECORD_AUDIO]?.let { micGranted = it }
        results[Manifest.permission.CAMERA]?.let { cameraGranted = it }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            results[Manifest.permission.POST_NOTIFICATIONS]?.let { notifGranted = it }
        }
    }

    var turnUrls by rememberSaveable(turnSettings.turnUrlsCsv) { mutableStateOf(turnSettings.turnUrlsCsv) }
    var turnUser by rememberSaveable(turnSettings.turnUsername) { mutableStateOf(turnSettings.turnUsername) }
    var turnCred by rememberSaveable(turnSettings.turnCredential) { mutableStateOf(turnSettings.turnCredential) }
    var turnEndpoint by rememberSaveable(turnSettings.turnEndpointUrl) { mutableStateOf(turnSettings.turnEndpointUrl) }
    var preferTls by rememberSaveable(turnSettings.preferTlsRelay) { mutableStateOf(turnSettings.preferTlsRelay) }

    var infoDialogTitle by remember { mutableStateOf<String?>(null) }
    var infoDialogBody by remember { mutableStateOf("") }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    val blockedUsers = (blockedUsersState as? UiState.Success)?.data.orEmpty()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("settings_back_button")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { innerPadding ->
        Box(
            modifier = modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 680.dp)
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Account
                SettingsSectionCard(title = "Account") {
                    Text(
                        text = "${profile.displayName} • ${profile.leafId}",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = "@${profile.username} • SIM-free internet calling account",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = onEditProfile,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Edit Profile & LeafTalk Bio")
                    }
                }

                // Theme Selection
                SettingsSectionCard(title = "Appearance") {
                    Text(
                        text = "Theme Mode",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AppThemeMode.entries.forEach { mode ->
                            FilterChip(
                                selected = currentThemeMode == mode,
                                onClick = { onThemeChange(mode) },
                                label = { Text(mode.name.lowercase().replaceFirstChar { it.uppercase() }) },
                                modifier = Modifier.testTag("theme_chip_${mode.name.lowercase()}")
                            )
                        }
                    }
                }

                // Notifications & Battery / Doze
                SettingsSectionCard(title = "Notifications & Background Delivery") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Incoming Call Alerts", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = "Show high-priority notifications for incoming calls",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = profile.notificationsEnabled,
                            onCheckedChange = { enabled ->
                                onUpdatePrivacyAndNotifications(null, enabled)
                            }
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "Background reliability note: Android Doze mode or manufacturer battery savers can delay background alerts, and force-stopped apps cannot receive calls until reopened. Disable battery restrictions for LeafTalk in system settings if calls arrive late.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = {
                            val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                data = Uri.fromParts("package", context.packageName, null)
                            }
                            context.startActivity(intent)
                        },
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Filled.Notifications, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Open App Notification & Battery Settings")
                    }
                }

                // Network & TURN Infrastructure
                SettingsSectionCard(title = "Network & TURN Infrastructure") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Router, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Current Network: ${networkStatus.label}",
                            style = MaterialTheme.typography.titleMedium
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = if (turnSettings.hasConfiguredTurn) {
                            "TURN relay configured. Symmetric NATs and cellular firewalls are supported."
                        } else {
                            "Currently using public STUN only. Restrictive corporate/cellular NATs require a TURN server (UDP, TCP, or TLS) or an ephemeral TURN credentials endpoint."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = turnEndpoint,
                        onValueChange = { turnEndpoint = it },
                        label = { Text("Ephemeral TURN Endpoint URL (Optional)") },
                        placeholder = { Text("https://example.com/api/turn-credentials") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = turnUrls,
                        onValueChange = { turnUrls = it },
                        label = { Text("TURN URIs (comma-separated UDP/TCP/TLS)") },
                        placeholder = { Text("turn:host:3478?transport=udp,turns:host:5349?transport=tcp") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = turnUser,
                            onValueChange = { turnUser = it },
                            label = { Text("TURN Username") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = turnCred,
                            onValueChange = { turnCred = it },
                            label = { Text("Temp Credential") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Prefer TURN over TLS (turns:)", style = MaterialTheme.typography.bodyMedium)
                        Switch(checked = preferTls, onCheckedChange = { preferTls = it })
                    }
                    Spacer(Modifier.height(8.dp))
                    Button(
                        onClick = {
                            onSaveTurnSettings(
                                TurnSettings(
                                    turnUrlsCsv = turnUrls,
                                    turnUsername = turnUser,
                                    turnCredential = turnCred,
                                    turnEndpointUrl = turnEndpoint,
                                    preferTlsRelay = preferTls
                                )
                            )
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Save ICE / TURN Settings")
                    }
                }

                // Privacy & Blocked Users
                SettingsSectionCard(title = "Privacy & Blocked Users") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Allow Calls From Anyone", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = "When off, only your saved LeafTalk contacts should reach you",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = profile.allowCallsFromAnyone,
                            onCheckedChange = { allow ->
                                onUpdatePrivacyAndNotifications(allow, null)
                            }
                        )
                    }

                    HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))

                    Text("Blocked Users (${blockedUsers.size})", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(6.dp))
                    if (blockedUsers.isEmpty()) {
                        Text(
                            text = "No blocked users.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            blockedUsers.forEach { blocked ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Filled.Block, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(8.dp))
                                        Column {
                                            Text(blocked.blockedDisplayName, style = MaterialTheme.typography.bodyMedium)
                                            Text(
                                                blocked.blockedLeafId,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                    TextButton(onClick = { onUnblockUser(blocked.blockedId) }) {
                                        Text("Unblock")
                                    }
                                }
                            }
                        }
                    }
                }

                // Permissions
                SettingsSectionCard(title = "Permissions") {
                    PermissionRow(
                        icon = Icons.Filled.Mic,
                        title = "Microphone",
                        granted = micGranted,
                        onRequest = { permLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO)) }
                    )
                    PermissionRow(
                        icon = Icons.Filled.CameraAlt,
                        title = "Camera",
                        granted = cameraGranted,
                        onRequest = { permLauncher.launch(arrayOf(Manifest.permission.CAMERA)) }
                    )
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        PermissionRow(
                            icon = Icons.Filled.Notifications,
                            title = "Notifications",
                            granted = notifGranted,
                            onRequest = { permLauncher.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS)) }
                        )
                    }
                }

                // Legal, Support & About
                SettingsSectionCard(title = "About & Legal") {
                    SettingsLinkRow(Icons.Filled.Info, "About LeafTalk") {
                        infoDialogTitle = "About LeafTalk v1.0"
                        infoDialogBody = "LeafTalk is a SIM-free internet voice and video calling application powered by WebRTC and Firebase.\n\nTagline: Connect. Communicate. Grow.\n\n${context.getString(R.string.emergency_disclaimer)}"
                    }
                    SettingsLinkRow(Icons.Filled.HelpOutline, "Help & Support") {
                        infoDialogTitle = "Help & Support"
                        infoDialogBody = "• Calling requires an active Wi-Fi or mobile internet connection.\n• Share your LEAF-XXXXXX ID so friends can find you in Discover.\n• If calls fail behind strict corporate/mobile NATs, configure a TURN server (UDP/TCP/TLS) under Network & TURN Infrastructure."
                    }
                    SettingsLinkRow(Icons.Filled.Security, "Privacy Policy") {
                        infoDialogTitle = "Privacy Policy"
                        infoDialogBody = "LeafTalk never accesses your phone contacts automatically and never records voice or video calls. WebRTC media streams are encrypted in transit via DTLS-SRTP. Only your public discovery fields (display name, username, LeafTalk ID, and chosen avatar) are resolvable by authenticated LeafTalk users."
                    }
                    SettingsLinkRow(Icons.Filled.Policy, "Terms of Service") {
                        infoDialogTitle = "Terms of Service"
                        infoDialogBody = "By using LeafTalk, you agree to communicate respectfully, not abuse or harass other callers, and acknowledge that LeafTalk is an internet-only VoIP service that does not support cellular PSTN or emergency calling."
                    }
                }

                // Account Actions
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(
                        onClick = onLogout,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("settings_logout_button")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Sign Out")
                    }

                    Button(
                        onClick = { showDeleteConfirm = true },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.error
                        ),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("settings_delete_account_button")
                    ) {
                        Icon(Icons.Filled.DeleteForever, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Delete LeafTalk Account")
                    }
                }

                Text(
                    text = stringResource(id = R.string.emergency_disclaimer),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 24.dp)
                )
            }
        }
    }

    if (infoDialogTitle != null) {
        AlertDialog(
            onDismissRequest = { infoDialogTitle = null },
            title = { Text(infoDialogTitle.orEmpty()) },
            text = { Text(infoDialogBody) },
            confirmButton = {
                TextButton(onClick = { infoDialogTitle = null }) {
                    Text("Close")
                }
            }
        )
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Delete Account?") },
            text = {
                Text("This permanently releases your LeafTalk ID (${profile.leafId}), username (@${profile.username}), and deletes your profile data.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteConfirm = false
                        onDeleteAccount()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Delete Forever")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun SettingsSectionCard(
    title: String,
    content: @Composable () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.height(10.dp))
            content()
        }
    }
}

@Composable
private fun PermissionRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    granted: Boolean,
    onRequest: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            Text(title, style = MaterialTheme.typography.bodyMedium)
        }
        if (granted) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.CheckCircle, contentDescription = "Granted", tint = EmeraldGreen, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("Granted", style = MaterialTheme.typography.labelMedium, color = EmeraldGreen)
            }
        } else {
            TextButton(onClick = onRequest) {
                Text("Grant")
            }
        }
    }
}

@Composable
private fun SettingsLinkRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    onClick: () -> Unit
) {
    TextButton(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(12.dp))
            Text(title, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
        }
    }
}
