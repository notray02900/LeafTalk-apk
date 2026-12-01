package com.leaftalk.app.core.di

import android.content.Context
import com.google.firebase.firestore.FirebaseFirestore
import com.leaftalk.app.R
import com.leaftalk.app.core.network.IceServerProvider
import com.leaftalk.app.core.network.NetworkMonitor
import com.leaftalk.app.core.network.TurnConfigStore
import com.leaftalk.app.core.notifications.CallNotificationManager
import com.leaftalk.app.core.webrtc.CallCoordinator
import com.leaftalk.app.core.webrtc.WebRtcEngine
import com.leaftalk.app.data.repositories.CallHistoryRepository
import com.leaftalk.app.data.repositories.CallSignalingRepository
import com.leaftalk.app.data.repositories.UserRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class LeafTalkContainer(context: Context) {
    private val appContext = context.applicationContext
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val firestore: FirebaseFirestore by lazy {
        FirebaseFirestore.getInstance(appContext.getString(R.string.firestore_database_id))
    }

    val networkMonitor: NetworkMonitor by lazy { NetworkMonitor(appContext) }
    val turnConfigStore: TurnConfigStore by lazy { TurnConfigStore(appContext) }
    val iceServerProvider: IceServerProvider by lazy { IceServerProvider(turnConfigStore) }
    val callNotificationManager: CallNotificationManager by lazy {
        CallNotificationManager(appContext).also { it.ensureChannels() }
    }

    val userRepository: UserRepository by lazy { UserRepository(firestore) }
    val callSignalingRepository: CallSignalingRepository by lazy { CallSignalingRepository(firestore) }
    val callHistoryRepository: CallHistoryRepository by lazy { CallHistoryRepository(firestore) }

    private var activeUserId: String? = null
    private var activeCoordinator: CallCoordinator? = null

    @Synchronized
    fun coordinatorForUser(userId: String): CallCoordinator {
        val current = activeCoordinator
        if (current != null && activeUserId == userId) {
            return current
        }
        current?.dispose()
        val created = CallCoordinator(
            context = appContext,
            currentUserId = userId,
            userRepository = userRepository,
            signalingRepository = callSignalingRepository,
            historyRepository = callHistoryRepository,
            webRtcEngine = WebRtcEngine(appContext, iceServerProvider, appScope),
            notificationManager = callNotificationManager,
            networkMonitor = networkMonitor
        )
        activeUserId = userId
        activeCoordinator = created
        return created
    }

    @Synchronized
    fun activeCallCoordinatorOrNull(): CallCoordinator? = activeCoordinator

    @Synchronized
    fun clearUserSession() {
        activeCoordinator?.dispose()
        activeCoordinator = null
        activeUserId = null
    }
}
