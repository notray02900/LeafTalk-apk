package com.leaftalk.app.features.home

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.messaging.FirebaseMessaging
import com.leaftalk.app.core.network.NetworkMonitor
import com.leaftalk.app.core.network.NetworkStatus
import com.leaftalk.app.core.network.TurnConfigStore
import com.leaftalk.app.core.network.TurnSettings
import com.leaftalk.app.data.models.AppThemeMode
import com.leaftalk.app.data.models.BlockedUser
import com.leaftalk.app.data.models.CallHistoryRecord
import com.leaftalk.app.data.models.OnlineStatus
import com.leaftalk.app.data.models.SavedContact
import com.leaftalk.app.data.models.UiState
import com.leaftalk.app.data.models.UserPrivateProfile
import com.leaftalk.app.data.models.UserPublicProfile
import com.leaftalk.app.data.repositories.CallHistoryRepository
import com.leaftalk.app.data.repositories.UserRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

data class DiscoveryState(
    val query: String = "",
    val isSearching: Boolean = false,
    val result: UserPublicProfile? = null,
    val notFound: Boolean = false,
    val errorMessage: String? = null
)

class MainSessionViewModel(
    private val currentUserId: String,
    private val userRepository: UserRepository,
    private val historyRepository: CallHistoryRepository,
    private val turnConfigStore: TurnConfigStore,
    networkMonitor: NetworkMonitor
) : ViewModel() {

    val networkStatus: StateFlow<NetworkStatus> = networkMonitor.status

    val profileState: StateFlow<UiState<UserPrivateProfile?>> =
        userRepository.observePrivateProfile(currentUserId)
            .map<UserPrivateProfile?, UiState<UserPrivateProfile?>> { UiState.Success(it) }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val root = firestoreError ?: error
                Log.w(TAG, "Error observing profile", root)
                emit(UiState.Error(root.message ?: "Failed to load profile"))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
                initialValue = UiState.Loading
            )

    val contactsState: StateFlow<UiState<List<SavedContact>>> =
        userRepository.observeSavedContacts(currentUserId)
            .map<List<SavedContact>, UiState<List<SavedContact>>> { UiState.Success(it) }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val root = firestoreError ?: error
                Log.w(TAG, "Error observing contacts", root)
                emit(UiState.Error(root.message ?: "Failed to load contacts"))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
                initialValue = UiState.Loading
            )

    val historyState: StateFlow<UiState<List<CallHistoryRecord>>> =
        historyRepository.observeCallHistory(currentUserId)
            .map<List<CallHistoryRecord>, UiState<List<CallHistoryRecord>>> { UiState.Success(it) }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val root = firestoreError ?: error
                Log.w(TAG, "Error observing call history", root)
                emit(UiState.Error(root.message ?: "Failed to load call history"))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
                initialValue = UiState.Loading
            )

    val blockedUsersState: StateFlow<UiState<List<BlockedUser>>> =
        userRepository.observeBlockedUsers(currentUserId)
            .map<List<BlockedUser>, UiState<List<BlockedUser>>> { UiState.Success(it) }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val root = firestoreError ?: error
                Log.w(TAG, "Error observing blocked users", root)
                emit(UiState.Error(root.message ?: "Failed to load blocked users"))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
                initialValue = UiState.Loading
            )

    private val _discoveryState = MutableStateFlow(DiscoveryState())
    val discoveryState: StateFlow<DiscoveryState> = _discoveryState.asStateFlow()

    private val _actionMessage = MutableStateFlow<String?>(null)
    val actionMessage: StateFlow<String?> = _actionMessage.asStateFlow()

    private val _isSaving = MutableStateFlow(false)
    val isSaving: StateFlow<Boolean> = _isSaving.asStateFlow()

    init {
        viewModelScope.launch {
            userRepository.updateOnlineStatus(currentUserId, OnlineStatus.ONLINE)
            syncFcmTokenSafely()
        }
    }

    private suspend fun syncFcmTokenSafely() {
        try {
            val token = FirebaseMessaging.getInstance().token.await()
            if (token.isNotBlank()) {
                userRepository.updateFcmToken(currentUserId, token)
            }
        } catch (_: Exception) {
            // FCM may be unavailable in environments without GMS Play Services or FCM configured
        }
    }

    fun createProfile(
        username: String,
        displayName: String,
        bio: String,
        avatarUrl: String
    ) {
        viewModelScope.launch {
            _isSaving.value = true
            val result = userRepository.createProfileWithUniqueLeafId(
                userId = currentUserId,
                usernameInput = username,
                displayNameInput = displayName,
                bioInput = bio,
                avatarUrlInput = avatarUrl
            )
            _isSaving.value = false
            result.onFailure {
                _actionMessage.value = it.localizedMessage ?: "Failed to create LeafTalk profile"
            }
        }
    }

    fun updateProfile(
        existing: UserPrivateProfile,
        newUsername: String,
        newDisplayName: String,
        newBio: String,
        newAvatarUrl: String,
        onSuccess: () -> Unit = {}
    ) {
        viewModelScope.launch {
            _isSaving.value = true
            val result = userRepository.updateProfile(
                existing = existing,
                newUsernameInput = newUsername,
                newDisplayNameInput = newDisplayName,
                newBioInput = newBio,
                newAvatarUrlInput = newAvatarUrl
            )
            _isSaving.value = false
            result.onSuccess {
                _actionMessage.value = "Profile updated"
                onSuccess()
            }.onFailure {
                _actionMessage.value = it.localizedMessage ?: "Failed to update profile"
            }
        }
    }

    fun updateDiscoveryQuery(query: String) {
        _discoveryState.value = _discoveryState.value.copy(
            query = query,
            notFound = false,
            errorMessage = null
        )
    }

    fun searchUser(queryOverride: String? = null) {
        val q = (queryOverride ?: _discoveryState.value.query).trim()
        if (q.isBlank()) {
            _discoveryState.value = DiscoveryState()
            return
        }
        viewModelScope.launch {
            _discoveryState.value = _discoveryState.value.copy(
                query = q,
                isSearching = true,
                notFound = false,
                errorMessage = null
            )
            val result = userRepository.findUserByQuery(q)
            result.fold(
                onSuccess = { profile ->
                    _discoveryState.value = _discoveryState.value.copy(
                        isSearching = false,
                        result = profile,
                        notFound = profile == null
                    )
                },
                onFailure = { error ->
                    _discoveryState.value = _discoveryState.value.copy(
                        isSearching = false,
                        result = null,
                        errorMessage = error.localizedMessage ?: "Search failed"
                    )
                }
            )
        }
    }

    fun clearDiscovery() {
        _discoveryState.value = DiscoveryState()
    }

    suspend fun resolvePublicProfile(uid: String): UserPublicProfile? {
        return userRepository.getPublicProfile(uid).getOrNull()
    }

    fun saveContact(profile: UserPublicProfile) {
        viewModelScope.launch {
            val result = userRepository.saveContact(currentUserId, profile)
            result.onSuccess {
                _actionMessage.value = "${profile.displayName} saved to quick contacts"
            }.onFailure {
                _actionMessage.value = it.localizedMessage ?: "Could not save contact"
            }
        }
    }

    fun removeContact(contactUid: String) {
        viewModelScope.launch {
            userRepository.removeContact(currentUserId, contactUid)
                .onSuccess { _actionMessage.value = "Contact removed" }
        }
    }

    fun blockUser(targetUid: String, displayName: String, leafId: String) {
        viewModelScope.launch {
            userRepository.blockUser(currentUserId, targetUid, displayName, leafId)
                .onSuccess { _actionMessage.value = "$displayName has been blocked" }
                .onFailure { _actionMessage.value = it.localizedMessage ?: "Failed to block user" }
        }
    }

    fun unblockUser(blockedUid: String) {
        viewModelScope.launch {
            userRepository.unblockUser(currentUserId, blockedUid)
                .onSuccess { _actionMessage.value = "User unblocked" }
                .onFailure { _actionMessage.value = it.localizedMessage ?: "Failed to unblock user" }
        }
    }

    fun reportUser(targetUid: String, reason: String, details: String) {
        viewModelScope.launch {
            userRepository.reportUser(currentUserId, targetUid, reason, details)
                .onSuccess { _actionMessage.value = "Report submitted. Thank you for keeping LeafTalk safe." }
                .onFailure { _actionMessage.value = it.localizedMessage ?: "Failed to submit report" }
        }
    }

    fun deleteCallHistoryRecord(recordId: String) {
        viewModelScope.launch {
            historyRepository.deleteCallHistoryRecord(currentUserId, recordId)
                .onSuccess { _actionMessage.value = "Call record deleted" }
        }
    }

    fun updateThemeMode(mode: AppThemeMode) {
        viewModelScope.launch {
            turnConfigStore.setThemeMode(mode)
            userRepository.updatePreferences(currentUserId, themeMode = mode)
        }
    }

    fun updatePrivacyAndNotificationPrefs(
        allowCallsFromAnyone: Boolean? = null,
        notificationsEnabled: Boolean? = null
    ) {
        viewModelScope.launch {
            userRepository.updatePreferences(
                userId = currentUserId,
                allowCallsFromAnyone = allowCallsFromAnyone,
                notificationsEnabled = notificationsEnabled
            )
        }
    }

    fun saveTurnSettings(settings: TurnSettings) {
        viewModelScope.launch {
            turnConfigStore.updateTurnSettings(settings)
            _actionMessage.value = "ICE / TURN configuration saved"
        }
    }

    suspend fun deleteAccountAndPrepareSignOut(profile: UserPrivateProfile?): Result<Unit> {
        return if (profile != null) {
            userRepository.deleteUserAccountData(currentUserId, profile.leafId, profile.username)
        } else {
            Result.success(Unit)
        }
    }

    fun clearMessage() {
        _actionMessage.value = null
    }

    private companion object {
        const val TAG = "MainSessionVM"
        const val STOP_TIMEOUT_MS = 5000L
    }
}
