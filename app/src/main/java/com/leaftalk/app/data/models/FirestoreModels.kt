package com.leaftalk.app.data.models

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

enum class AppThemeMode {
    SYSTEM, LIGHT, DARK;

    companion object {
        fun fromRaw(raw: String?): AppThemeMode =
            entries.firstOrNull { it.name == raw } ?: SYSTEM
    }
}

enum class OnlineStatus {
    ONLINE, IN_CALL, OFFLINE;

    companion object {
        fun fromRaw(raw: String?): OnlineStatus =
            entries.firstOrNull { it.name == raw } ?: OFFLINE
    }
}

enum class CallType {
    VOICE, VIDEO;

    companion object {
        fun fromRaw(raw: String?): CallType =
            entries.firstOrNull { it.name == raw } ?: VOICE
    }
}

enum class CallStatus {
    RINGING, CONNECTING, CONNECTED, RECONNECTING, ENDED, DECLINED, MISSED, CANCELLED, FAILED;

    fun isTerminal(): Boolean = this in setOf(ENDED, DECLINED, MISSED, CANCELLED, FAILED)

    companion object {
        fun fromRaw(raw: String?): CallStatus =
            entries.firstOrNull { it.name == raw } ?: ENDED
    }
}

enum class CallDirection {
    INCOMING, OUTGOING;

    companion object {
        fun fromRaw(raw: String?): CallDirection =
            entries.firstOrNull { it.name == raw } ?: OUTGOING
    }
}

enum class CallOutcome {
    COMPLETED, MISSED, DECLINED, FAILED, CANCELLED;

    companion object {
        fun fromRaw(raw: String?): CallOutcome =
            entries.firstOrNull { it.name == raw } ?: COMPLETED
    }
}

@Keep
@IgnoreExtraProperties
data class UserPrivateProfile(
    @DocumentId val id: String = "",
    val uid: String = "",
    val leafId: String = "",
    val username: String = "",
    val displayName: String = "",
    val avatarUrl: String = "",
    val bio: String = "",
    val fcmToken: String = "",
    val allowCallsFromAnyone: Boolean = true,
    val notificationsEnabled: Boolean = true,
    val themeMode: String = AppThemeMode.SYSTEM.name,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class UserPublicProfile(
    @DocumentId val id: String = "",
    val uid: String = "",
    val leafId: String = "",
    val username: String = "",
    val usernameLower: String = "",
    val displayName: String = "",
    val avatarUrl: String = "",
    val bio: String = "",
    val onlineStatus: String = OnlineStatus.ONLINE.name,
    @ServerTimestamp val lastSeenAt: Timestamp? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class SavedContact(
    @DocumentId val id: String = "",
    val uid: String = "",
    val leafId: String = "",
    val username: String = "",
    val displayName: String = "",
    val avatarUrl: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class CallSession(
    @DocumentId val callId: String = "",
    val callerId: String = "",
    val receiverId: String = "",
    val participantIds: List<String> = emptyList(),
    val callerName: String = "",
    val callerLeafId: String = "",
    val callerAvatarUrl: String = "",
    val receiverName: String = "",
    val receiverLeafId: String = "",
    val receiverAvatarUrl: String = "",
    val callType: String = CallType.VOICE.name,
    val status: String = CallStatus.RINGING.name,
    val sdpOffer: String? = null,
    val sdpAnswer: String? = null,
    val durationSeconds: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    val acceptedAt: Timestamp? = null,
    val endedAt: Timestamp? = null,
    val expiresAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class IceCandidateRecord(
    @DocumentId val id: String = "",
    val participantIds: List<String> = emptyList(),
    val senderId: String = "",
    val sdpMid: String = "",
    val sdpMLineIndex: Long = 0L,
    val candidate: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class CallHistoryRecord(
    @DocumentId val id: String = "",
    val userId: String = "",
    val callId: String = "",
    val otherUserId: String = "",
    val otherDisplayName: String = "",
    val otherLeafId: String = "",
    val otherAvatarUrl: String = "",
    val direction: String = CallDirection.OUTGOING.name,
    val callType: String = CallType.VOICE.name,
    val outcome: String = CallOutcome.COMPLETED.name,
    val duration: Long = 0L,
    @ServerTimestamp val timestamp: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class BlockedUser(
    @DocumentId val id: String = "",
    val blockerId: String = "",
    val blockedId: String = "",
    val blockedDisplayName: String = "",
    val blockedLeafId: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null
)
