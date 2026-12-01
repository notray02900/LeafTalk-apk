package com.leaftalk.app.core.notifications

import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.leaftalk.app.LeafTalkApp
import com.leaftalk.app.data.models.CallType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class LeafTalkMessagingService : FirebaseMessagingService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        val uid = Firebase.auth.currentUser?.uid ?: return
        val app = applicationContext as? LeafTalkApp ?: return
        serviceScope.launch {
            app.container.userRepository.updateFcmToken(uid, token)
        }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)
        val data = message.data
        if (data["type"] == "incoming_call") {
            val callId = data["callId"] ?: return
            val callerName = data["callerName"] ?: "LeafTalk Caller"
            val callerLeafId = data["callerLeafId"] ?: "LEAF-000000"
            val callType = CallType.fromRaw(data["callType"])
            Log.i(TAG, "FCM incoming call notification received for $callId")
            CallNotificationManager(this).showIncomingCallNotification(
                callId = callId,
                callerName = callerName,
                callerLeafId = callerLeafId,
                callType = callType
            )
        }
    }

    private companion object {
        const val TAG = "LeafTalkFCM"
    }
}
