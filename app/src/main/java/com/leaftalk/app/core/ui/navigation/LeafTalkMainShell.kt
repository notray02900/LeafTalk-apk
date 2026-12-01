package com.leaftalk.app.core.ui.navigation

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.credentials.CredentialManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.leaftalk.app.core.di.LeafTalkContainer
import com.leaftalk.app.core.network.TurnSettings
import com.leaftalk.app.core.security.signOutUser
import com.leaftalk.app.core.webrtc.CallCoordinator
import com.leaftalk.app.data.models.AppThemeMode
import com.leaftalk.app.data.models.CallType
import com.leaftalk.app.data.models.OnlineStatus
import com.leaftalk.app.data.models.UserPrivateProfile
import com.leaftalk.app.data.models.UserPublicProfile
import com.leaftalk.app.features.callhistory.CallHistoryScreen
import com.leaftalk.app.features.calls.IncomingCallScreen
import com.leaftalk.app.features.calls.VideoCallScreen
import com.leaftalk.app.features.calls.VoiceCallScreen
import com.leaftalk.app.features.discovery.DiscoverScreen
import com.leaftalk.app.features.home.HomeScreen
import com.leaftalk.app.features.home.MainSessionViewModel
import com.leaftalk.app.features.profile.ProfileScreen
import com.leaftalk.app.features.settings.SettingsScreen
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

@Serializable
data object RouteHome

@Serializable
data object RouteCalls

@Serializable
data object RouteDiscover

@Serializable
data object RouteProfile

@Serializable
data object RouteSettings

private data class TopLevelTab(
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val route: Any,
    val tag: String
)

private sealed interface PendingCallPermissionAction {
    data class Outgoing(
        val target: UserPublicProfile,
        val callType: CallType
    ) : PendingCallPermissionAction

    data class AcceptIncoming(
        val callId: String?,
        val callType: CallType
    ) : PendingCallPermissionAction
}

@Composable
fun LeafTalkMainShell(
    userId: String,
    profile: UserPrivateProfile,
    activeThemeMode: AppThemeMode,
    turnSettings: TurnSettings,
    container: LeafTalkContainer,
    viewModel: MainSessionViewModel,
    coordinator: CallCoordinator,
    pendingAcceptCallId: String?,
    onConsumePendingAcceptCall: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }
    val snackbarHostState = remember { SnackbarHostState() }

    val networkStatus by viewModel.networkStatus.collectAsStateWithLifecycle()
    val contactsState by viewModel.contactsState.collectAsStateWithLifecycle()
    val historyState by viewModel.historyState.collectAsStateWithLifecycle()
    val blockedUsersState by viewModel.blockedUsersState.collectAsStateWithLifecycle()
    val discoveryState by viewModel.discoveryState.collectAsStateWithLifecycle()
    val actionMessage by viewModel.actionMessage.collectAsStateWithLifecycle()
    val isSaving by viewModel.isSaving.collectAsStateWithLifecycle()
    val callState by coordinator.callState.collectAsStateWithLifecycle()

    var pendingPermissionAction by remember { mutableStateOf<PendingCallPermissionAction?>(null) }
    var askedNotificationPermission by rememberSaveable(userId) { mutableStateOf(false) }

    val callPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val action = pendingPermissionAction
        pendingPermissionAction = null
        if (action == null) return@rememberLauncherForActivityResult

        val needCamera = when (action) {
            is PendingCallPermissionAction.Outgoing -> action.callType == CallType.VIDEO
            is PendingCallPermissionAction.AcceptIncoming -> action.callType == CallType.VIDEO
        }
        val audioOk = results[Manifest.permission.RECORD_AUDIO] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        val cameraOk = !needCamera || results[Manifest.permission.CAMERA] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

        if (audioOk && cameraOk) {
            when (action) {
                is PendingCallPermissionAction.Outgoing ->
                    coordinator.startOutgoingCall(profile, action.target, action.callType)
                is PendingCallPermissionAction.AcceptIncoming ->
                    coordinator.acceptIncomingCall(action.callId)
            }
        } else {
            scope.launch {
                val missing = if (!audioOk && needCamera && !cameraOk) "Microphone and camera"
                else if (!audioOk) "Microphone"
                else "Camera"
                snackbarHostState.showSnackbar("$missing permission is required for LeafTalk calls.")
            }
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ -> }

    LaunchedEffect(userId, profile.notificationsEnabled) {
        if (!askedNotificationPermission &&
            profile.notificationsEnabled &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            askedNotificationPermission = true
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    fun hasCallPermissions(callType: CallType): Boolean {
        val micGranted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        val camGranted = callType != CallType.VIDEO || ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
        return micGranted && camGranted
    }

    fun requiredPermissionsFor(callType: CallType): Array<String> =
        if (callType == CallType.VIDEO) {
            arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA)
        } else {
            arrayOf(Manifest.permission.RECORD_AUDIO)
        }

    fun launchOutgoingCall(target: UserPublicProfile, callType: CallType) {
        if (target.uid == userId) return
        if (hasCallPermissions(callType)) {
            coordinator.startOutgoingCall(profile, target, callType)
        } else {
            pendingPermissionAction = PendingCallPermissionAction.Outgoing(target, callType)
            callPermissionLauncher.launch(requiredPermissionsFor(callType))
        }
    }

    fun launchOutgoingCallByUid(targetUid: String, callType: CallType) {
        if (targetUid.isBlank() || targetUid == userId) return
        scope.launch {
            val target = viewModel.resolvePublicProfile(targetUid)
            if (target == null) {
                snackbarHostState.showSnackbar("User profile is currently unavailable.")
            } else {
                launchOutgoingCall(target, callType)
            }
        }
    }

    fun launchAcceptIncoming(callId: String? = null, callType: CallType = callState.callType) {
        if (hasCallPermissions(callType)) {
            coordinator.acceptIncomingCall(callId)
        } else {
            pendingPermissionAction = PendingCallPermissionAction.AcceptIncoming(callId, callType)
            callPermissionLauncher.launch(requiredPermissionsFor(callType))
        }
    }

    LaunchedEffect(pendingAcceptCallId) {
        val targetCallId = pendingAcceptCallId ?: return@LaunchedEffect
        onConsumePendingAcceptCall()
        val session = container.callSignalingRepository.getCallSession(targetCallId).getOrNull()
        val type = CallType.fromRaw(session?.callType)
        launchAcceptIncoming(callId = targetCallId, callType = type)
    }

    LaunchedEffect(actionMessage) {
        val msg = actionMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearMessage()
    }

    LaunchedEffect(callState.errorMessage) {
        val err = callState.errorMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(err)
        coordinator.clearError()
    }

    // Full-screen Incoming or Active Call UI takes priority
    if (callState.hasIncomingRingingOverlay) {
        BackHandler(enabled = true) { }
        IncomingCallScreen(
            callState = callState,
            onAccept = { launchAcceptIncoming(callId = callState.callId, callType = callState.callType) },
            onDecline = { coordinator.declineIncomingCall(callState.callId) },
            modifier = modifier
        )
        return
    }

    if (callState.hasLiveCallScreen) {
        BackHandler(enabled = true) { }
        if (callState.callType == CallType.VIDEO) {
            VideoCallScreen(
                callState = callState,
                networkStatus = networkStatus,
                eglBaseContext = coordinator.eglBaseContext,
                onAttachVideoSinks = coordinator::attachVideoSinks,
                onToggleMute = coordinator::toggleMute,
                onToggleSpeaker = coordinator::toggleSpeaker,
                onToggleCamera = coordinator::toggleCamera,
                onSwitchCamera = coordinator::switchCamera,
                onEndCall = coordinator::endCall,
                modifier = modifier
            )
        } else {
            VoiceCallScreen(
                callState = callState,
                networkStatus = networkStatus,
                onToggleMute = coordinator::toggleMute,
                onToggleSpeaker = coordinator::toggleSpeaker,
                onEndCall = coordinator::endCall,
                modifier = modifier
            )
        }
        return
    }

    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination
    val isSettingsRoute = currentDestination?.hasRoute<RouteSettings>() == true

    val tabs = remember {
        listOf(
            TopLevelTab("Home", Icons.Filled.Home, Icons.Outlined.Home, RouteHome, "nav_home"),
            TopLevelTab("Calls", Icons.Filled.Call, Icons.Outlined.Call, RouteCalls, "nav_calls"),
            TopLevelTab("Discover", Icons.Filled.Search, Icons.Outlined.Search, RouteDiscover, "nav_discover"),
            TopLevelTab("Profile", Icons.Filled.Person, Icons.Outlined.Person, RouteProfile, "nav_profile")
        )
    }

    fun navigateToTab(route: Any) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    fun performSignOut() {
        signOutUser(
            credentialManager = credentialManager,
            scope = scope,
            beforeSignOut = {
                container.userRepository.updateOnlineStatus(userId, OnlineStatus.OFFLINE)
                container.clearUserSession()
            }
        )
    }

    fun performDeleteAccount() {
        scope.launch {
            val result = viewModel.deleteAccountAndPrepareSignOut(profile)
            result.fold(
                onSuccess = {
                    signOutUser(
                        credentialManager = credentialManager,
                        scope = scope,
                        beforeSignOut = { container.clearUserSession() }
                    )
                },
                onFailure = { error ->
                    snackbarHostState.showSnackbar(
                        error.localizedMessage ?: "Failed to delete account data"
                    )
                }
            )
        }
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val useNavigationRail = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            snackbarHost = {
                SnackbarHost(
                    hostState = snackbarHostState,
                    modifier = Modifier.navigationBarsPadding()
                )
            },
            bottomBar = {
                if (!useNavigationRail && !isSettingsRoute) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                        tonalElevation = 2.dp
                    ) {
                        tabs.forEach { tab ->
                            val selected = currentDestination?.hierarchy?.any {
                                it.hasRoute(tab.route::class)
                            } == true
                            NavigationBarItem(
                                selected = selected,
                                onClick = { navigateToTab(tab.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = tab.label
                                    )
                                },
                                label = { Text(tab.label) },
                                modifier = Modifier.testTag(tab.tag)
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useNavigationRail && !isSettingsRoute) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface,
                        modifier = Modifier
                            .fillMaxHeight()
                            .statusBarsPadding()
                            .navigationBarsPadding()
                    ) {
                        tabs.forEach { tab ->
                            val selected = currentDestination?.hierarchy?.any {
                                it.hasRoute(tab.route::class)
                            } == true
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateToTab(tab.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = tab.label
                                    )
                                },
                                label = { Text(tab.label) },
                                modifier = Modifier.testTag(tab.tag)
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxSize()
                        .then(if (!isSettingsRoute) Modifier.statusBarsPadding() else Modifier)
                ) {
                    NavHost(
                        navController = navController,
                        startDestination = RouteHome
                    ) {
                        composable<RouteHome> {
                            HomeScreen(
                                profile = profile,
                                networkStatus = networkStatus,
                                contactsState = contactsState,
                                historyState = historyState,
                                onSearchSubmit = { query ->
                                    viewModel.searchUser(query)
                                    navigateToTab(RouteDiscover)
                                },
                                onStartVoiceCallByUid = { uid -> launchOutgoingCallByUid(uid, CallType.VOICE) },
                                onStartVideoCallByUid = { uid -> launchOutgoingCallByUid(uid, CallType.VIDEO) },
                                onOpenDiscover = { navigateToTab(RouteDiscover) },
                                onOpenCalls = { navigateToTab(RouteCalls) },
                                onOpenProfile = { navigateToTab(RouteProfile) },
                                onOpenSettings = {
                                    navController.navigate(RouteSettings) {
                                        launchSingleTop = true
                                    }
                                }
                            )
                        }

                        composable<RouteCalls> {
                            CallHistoryScreen(
                                historyState = historyState,
                                networkStatus = networkStatus,
                                onVoiceCallByUid = { uid -> launchOutgoingCallByUid(uid, CallType.VOICE) },
                                onVideoCallByUid = { uid -> launchOutgoingCallByUid(uid, CallType.VIDEO) },
                                onDeleteRecord = viewModel::deleteCallHistoryRecord
                            )
                        }

                        composable<RouteDiscover> {
                            DiscoverScreen(
                                currentUserId = userId,
                                networkStatus = networkStatus,
                                discoveryState = discoveryState,
                                contactsState = contactsState,
                                blockedUsersState = blockedUsersState,
                                onQueryChange = viewModel::updateDiscoveryQuery,
                                onSearch = { viewModel.searchUser() },
                                onClearSearch = viewModel::clearDiscovery,
                                onStartVoiceCall = { target -> launchOutgoingCall(target, CallType.VOICE) },
                                onStartVideoCall = { target -> launchOutgoingCall(target, CallType.VIDEO) },
                                onStartVoiceCallByUid = { uid -> launchOutgoingCallByUid(uid, CallType.VOICE) },
                                onStartVideoCallByUid = { uid -> launchOutgoingCallByUid(uid, CallType.VIDEO) },
                                onSaveContact = viewModel::saveContact,
                                onRemoveContact = viewModel::removeContact,
                                onBlockUser = viewModel::blockUser,
                                onUnblockUser = viewModel::unblockUser,
                                onReportUser = viewModel::reportUser
                            )
                        }

                        composable<RouteProfile> {
                            ProfileScreen(
                                profile = profile,
                                isSaving = isSaving,
                                onSaveProfile = { newUsername, newDisplayName, newBio, newAvatarUrl ->
                                    viewModel.updateProfile(
                                        existing = profile,
                                        newUsername = newUsername,
                                        newDisplayName = newDisplayName,
                                        newBio = newBio,
                                        newAvatarUrl = newAvatarUrl
                                    )
                                },
                                onOpenSettings = {
                                    navController.navigate(RouteSettings) {
                                        launchSingleTop = true
                                    }
                                }
                            )
                        }

                        composable<RouteSettings> {
                            SettingsScreen(
                                profile = profile,
                                currentThemeMode = activeThemeMode,
                                networkStatus = networkStatus,
                                turnSettings = turnSettings,
                                blockedUsersState = blockedUsersState,
                                onBack = { navController.popBackStack() },
                                onEditProfile = {
                                    navController.popBackStack()
                                    navigateToTab(RouteProfile)
                                },
                                onThemeChange = viewModel::updateThemeMode,
                                onUpdatePrivacyAndNotifications = viewModel::updatePrivacyAndNotificationPrefs,
                                onSaveTurnSettings = viewModel::saveTurnSettings,
                                onUnblockUser = viewModel::unblockUser,
                                onDeleteAccount = ::performDeleteAccount,
                                onLogout = ::performSignOut
                            )
                        }
                    }
                }
            }
        }
    }
}
