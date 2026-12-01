package com.leaftalk.app.core.notifications

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.leaftalk.app.MainActivity
import com.leaftalk.app.R
import com.leaftalk.app.data.models.CallType

object CallNotificationIds {
    const val CHANNEL_INCOMING_CALLS = "leaftalk_incoming_calls"
    const val CHANNEL_ACTIVE_CALLS = "leaftalk_active_calls"
    const val INCOMING_CALL_NOTIFICATION_ID = 4101
    const val ACTIVE_CALL_NOTIFICATION_ID = 4102

    const val ACTION_OPEN_CALL = "com.leaftalk.app.ACTION_OPEN_CALL"
    const val ACTION_ACCEPT_CALL = "com.leaftalk.app.ACTION_ACCEPT_CALL"
    const val ACTION_DECLINE_CALL = "com.leaftalk.app.ACTION_DECLINE_CALL"
    const val ACTION_END_CALL = "com.leaftalk.app.ACTION_END_CALL"
    const val EXTRA_CALL_ID = "extra_call_id"
}

class CallNotificationManager(private val context: Context) {
    private val appContext = context.applicationContext
    private val notificationManager =
        appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    fun ensureChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ringtoneUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            val audioAttrs = AudioAttributes.Builder()
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                .build()

            val incomingChannel = NotificationChannel(
                CallNotificationIds.CHANNEL_INCOMING_CALLS,
                appContext.getString(R.string.channel_incoming_calls_name),
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = appContext.getString(R.string.channel_incoming_calls_desc)
                setSound(ringtoneUri, audioAttrs)
                enableVibration(true)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }

            val activeChannel = NotificationChannel(
                CallNotificationIds.CHANNEL_ACTIVE_CALLS,
                appContext.getString(R.string.channel_active_calls_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = appContext.getString(R.string.channel_active_calls_desc)
                setSound(null, null)
            }

            notificationManager.createNotificationChannel(incomingChannel)
            notificationManager.createNotificationChannel(activeChannel)
        }
    }

    fun hasNotificationPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun canUseFullScreenIntent(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            notificationManager.canUseFullScreenIntent()
        } else {
            true
        }
    }

    fun showIncomingCallNotification(
        callId: String,
        callerName: String,
        callerLeafId: String,
        callType: CallType
    ) {
        if (!hasNotificationPermission()) return
        ensureChannels()

        val openIntent = Intent(appContext, MainActivity::class.java).apply {
            action = CallNotificationIds.ACTION_OPEN_CALL
            putExtra(CallNotificationIds.EXTRA_CALL_ID, callId)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            appContext,
            100,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val acceptIntent = Intent(appContext, MainActivity::class.java).apply {
            action = CallNotificationIds.ACTION_ACCEPT_CALL
            putExtra(CallNotificationIds.EXTRA_CALL_ID, callId)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val acceptPending = PendingIntent.getActivity(
            appContext,
            101,
            acceptIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val declineIntent = Intent(appContext, CallActionReceiver::class.java).apply {
            action = CallNotificationIds.ACTION_DECLINE_CALL
            putExtra(CallNotificationIds.EXTRA_CALL_ID, callId)
        }
        val declinePending = PendingIntent.getBroadcast(
            appContext,
            102,
            declineIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val callTypeLabel = if (callType == CallType.VIDEO) "Video Call" else "Voice Call"

        val builder = NotificationCompat.Builder(appContext, CallNotificationIds.CHANNEL_INCOMING_CALLS)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(callerName)
            .setContentText("Incoming LeafTalk $callTypeLabel • $callerLeafId")
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .setContentIntent(openPending)
            .addAction(0, "Decline", declinePending)
            .addAction(0, "Accept", acceptPending)

        if (canUseFullScreenIntent()) {
            builder.setFullScreenIntent(openPending, true)
        }

        notificationManager.notify(CallNotificationIds.INCOMING_CALL_NOTIFICATION_ID, builder.build())
    }

    fun dismissIncomingCallNotification() {
        notificationManager.cancel(CallNotificationIds.INCOMING_CALL_NOTIFICATION_ID)
    }

    fun buildActiveCallNotification(
        callId: String,
        peerName: String,
        statusLabel: String,
        isVideoCall: Boolean
    ): Notification {
        ensureChannels()

        val openIntent = Intent(appContext, MainActivity::class.java).apply {
            action = CallNotificationIds.ACTION_OPEN_CALL
            putExtra(CallNotificationIds.EXTRA_CALL_ID, callId)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val openPending = PendingIntent.getActivity(
            appContext,
            200,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val endIntent = Intent(appContext, CallActionReceiver::class.java).apply {
            action = CallNotificationIds.ACTION_END_CALL
            putExtra(CallNotificationIds.EXTRA_CALL_ID, callId)
        }
        val endPending = PendingIntent.getBroadcast(
            appContext,
            201,
            endIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val kind = if (isVideoCall) "Video call" else "Voice call"

        return NotificationCompat.Builder(appContext, CallNotificationIds.CHANNEL_ACTIVE_CALLS)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("$peerName • $kind")
            .setContentText(statusLabel)
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setContentIntent(openPending)
            .addAction(0, "End Call", endPending)
            .build()
    }
}
