package com.leaftalk.app.core.notifications

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.content.ContextCompat

class CallForegroundService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        val callId = intent?.getStringExtra(EXTRA_CALL_ID).orEmpty()
        val peerName = intent?.getStringExtra(EXTRA_PEER_NAME).orEmpty().ifBlank { "LeafTalk Call" }
        val status = intent?.getStringExtra(EXTRA_STATUS).orEmpty().ifBlank { "Call in progress" }
        val isVideo = intent?.getBooleanExtra(EXTRA_IS_VIDEO, false) ?: false

        val notification = CallNotificationManager(this)
            .buildActiveCallNotification(callId, peerName, status, isVideo)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val type = if (isVideo) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE or ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
            } else {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            }
            startForeground(CallNotificationIds.ACTIVE_CALL_NOTIFICATION_ID, notification, type)
        } else {
            startForeground(CallNotificationIds.ACTIVE_CALL_NOTIFICATION_ID, notification)
        }

        return START_NOT_STICKY
    }

    companion object {
        private const val ACTION_START = "com.leaftalk.app.FGS_START"
        private const val ACTION_STOP = "com.leaftalk.app.FGS_STOP"
        private const val EXTRA_CALL_ID = "call_id"
        private const val EXTRA_PEER_NAME = "peer_name"
        private const val EXTRA_STATUS = "status"
        private const val EXTRA_IS_VIDEO = "is_video"

        fun start(
            context: Context,
            callId: String,
            peerName: String,
            status: String,
            isVideo: Boolean
        ) {
            val intent = Intent(context, CallForegroundService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_CALL_ID, callId)
                putExtra(EXTRA_PEER_NAME, peerName)
                putExtra(EXTRA_STATUS, status)
                putExtra(EXTRA_IS_VIDEO, isVideo)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, CallForegroundService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }
    }
}
