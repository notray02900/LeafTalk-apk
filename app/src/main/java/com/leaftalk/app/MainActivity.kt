package com.leaftalk.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.leaftalk.app.core.network.LocalAppPreferences
import com.leaftalk.app.core.notifications.CallNotificationIds
import com.leaftalk.app.core.security.attemptAutoSignIn
import com.leaftalk.app.core.security.authStateFlow
import com.leaftalk.app.core.security.signOutUser
import com.leaftalk.app.core.ui.navigation.LeafTalkMainShell
import com.leaftalk.app.core.ui.theme.LeafTalkTheme
import com.leaftalk.app.data.models.AppThemeMode
import com.leaftalk.app.data.models.UiState
import com.leaftalk.app.features.home.MainSessionViewModel
import com.leaftalk.app.features.onboarding.AuthScreen
import com.leaftalk.app.features.onboarding.ProfileSetupScreen
import com.leaftalk.app.features.onboarding.SplashScreen
import com.leaftalk.app.features.onboarding.WelcomeIntroScreen
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private var pendingAcceptCallIdState by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleCallIntent(intent)

        val appContainer = (application as LeafTalkApp).container

        setContent {
            val localPrefs by appContainer.turnConfigStore.preferencesFlow.collectAsStateWithLifecycle(
                initialValue = LocalAppPreferences()
            )
            val currentUser by Firebase.auth.authStateFlow().collectAsStateWithLifecycle(
                initialValue = Firebase.auth.currentUser
            )

            val context = LocalContext.current
            val scope = rememberCoroutineScope()
            val credentialManager = remember(context) { CredentialManager.create(context) }

            var isCheckingAutoSignIn by remember { mutableStateOf(currentUser == null) }
            var forceShowIntro by rememberSaveable { mutableStateOf(false) }

            LaunchedEffect(Unit) {
                if (Firebase.auth.currentUser == null) {
                    attemptAutoSignIn(
                        context = context,
                        credentialManager = credentialManager,
                        onAuthSuccess = { isCheckingAutoSignIn = false },
                        onUnauthenticated = { isCheckingAutoSignIn = false },
                        scope = scope
                    )
                } else {
                    isCheckingAutoSignIn = false
                }
            }

            LeafTalkTheme(themeMode = localPrefs.themeMode) {
                if (isCheckingAutoSignIn && currentUser == null) {
                    SplashScreen()
                } else if (currentUser == null) {
                    LaunchedEffect(Unit) {
                        appContainer.clearUserSession()
                    }
                    if (!localPrefs.hasSeenOnboarding || forceShowIntro) {
                        WelcomeIntroScreen(
                            onContinueToAuth = {
                                forceShowIntro = false
                                scope.launch {
                                    appContainer.turnConfigStore.setOnboardingSeen(true)
                                }
                            }
                        )
                    } else {
                        AuthScreen(
                            onAuthSuccess = { },
                            onBackToIntro = { forceShowIntro = true }
                        )
                    }
                } else {
                    val user = currentUser!!
                    key(user.uid) {
                        val sessionViewModel: MainSessionViewModel = viewModel(
                            key = user.uid,
                            factory = viewModelFactory {
                                initializer {
                                    MainSessionViewModel(
                                        currentUserId = user.uid,
                                        userRepository = appContainer.userRepository,
                                        historyRepository = appContainer.callHistoryRepository,
                                        turnConfigStore = appContainer.turnConfigStore,
                                        networkMonitor = appContainer.networkMonitor
                                    )
                                }
                            }
                        )
                        val coordinator = remember(user.uid) {
                            appContainer.coordinatorForUser(user.uid)
                        }
                        val profileState by sessionViewModel.profileState.collectAsStateWithLifecycle()
                        val actionMessage by sessionViewModel.actionMessage.collectAsStateWithLifecycle()
                        val isSaving by sessionViewModel.isSaving.collectAsStateWithLifecycle()

                        when (val state = profileState) {
                            is UiState.Loading -> {
                                SplashScreen()
                            }

                            is UiState.Error -> {
                                ProfileLoadErrorScreen(
                                    message = state.message,
                                    onSignOut = {
                                        signOutUser(
                                            credentialManager = credentialManager,
                                            scope = scope,
                                            beforeSignOut = { appContainer.clearUserSession() }
                                        )
                                    }
                                )
                            }

                            is UiState.Success -> {
                                val profile = state.data
                                if (profile == null) {
                                    ProfileSetupScreen(
                                        suggestedDisplayName = user.displayName.orEmpty(),
                                        isSaving = isSaving,
                                        errorMessage = actionMessage,
                                        onCreateProfile = { username, displayName, bio, avatarUrl ->
                                            sessionViewModel.clearMessage()
                                            sessionViewModel.createProfile(
                                                username = username,
                                                displayName = displayName,
                                                bio = bio,
                                                avatarUrl = avatarUrl
                                            )
                                        },
                                        onSignOut = {
                                            signOutUser(
                                                credentialManager = credentialManager,
                                                scope = scope,
                                                beforeSignOut = { appContainer.clearUserSession() }
                                            )
                                        }
                                    )
                                } else {
                                    val effectiveTheme = if (localPrefs.themeMode != AppThemeMode.SYSTEM) {
                                        localPrefs.themeMode
                                    } else {
                                        AppThemeMode.fromRaw(profile.themeMode)
                                    }

                                    LeafTalkTheme(themeMode = effectiveTheme) {
                                        LeafTalkMainShell(
                                            userId = user.uid,
                                            profile = profile,
                                            activeThemeMode = effectiveTheme,
                                            turnSettings = localPrefs.turnSettings,
                                            container = appContainer,
                                            viewModel = sessionViewModel,
                                            coordinator = coordinator,
                                            pendingAcceptCallId = pendingAcceptCallIdState,
                                            onConsumePendingAcceptCall = { pendingAcceptCallIdState = null }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleCallIntent(intent)
    }

    private fun handleCallIntent(intent: Intent?) {
        if (intent?.action == CallNotificationIds.ACTION_ACCEPT_CALL) {
            val callId = intent.getStringExtra(CallNotificationIds.EXTRA_CALL_ID)
            if (!callId.isNullOrBlank()) {
                pendingAcceptCallIdState = callId
            }
        }
    }
}

@Composable
private fun ProfileLoadErrorScreen(
    message: String,
    onSignOut: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Card(
            shape = RoundedCornerShape(22.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            modifier = Modifier.widthIn(max = 460.dp)
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Unable to Load Profile",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.error
                )
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(4.dp))
                OutlinedButton(
                    onClick = onSignOut,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("error_sign_out_button")
                ) {
                    Text("Sign Out")
                }
            }
        }
    }
}
