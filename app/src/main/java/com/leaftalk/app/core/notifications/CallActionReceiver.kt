package com.leaftalk.app.core.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.leaftalk.app.LeafTalkApp

class CallActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as? LeafTalkApp ?: return
        val coordinator = app.container.activeCallCoordinatorOrNull()
        val callId = intent.getStringExtra(CallNotificationIds.EXTRA_CALL_ID)

        when (intent.action) {
            CallNotificationIds.ACTION_DECLINE_CALL -> {
                CallNotificationManager(context).dismissIncomingCallNotification()
                coordinator?.declineIncomingCall(callId)
            }
            CallNotificationIds.ACTION_END_CALL -> {
                coordinator?.endCall()
            }
        }
    }
}
