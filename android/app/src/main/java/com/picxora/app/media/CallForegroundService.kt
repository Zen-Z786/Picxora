package com.picxora.app.media

import android.Manifest
import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.google.firebase.FirebaseApp
import com.google.firebase.firestore.FirebaseFirestore
import com.picxora.app.CallActivity
import com.picxora.app.R

class CallForegroundService : Service() {

    companion object {
        const val ACTION_START = "com.picxora.app.CALL_SVC_START"
        const val ACTION_UPGRADE_PROJECTION = "com.picxora.app.CALL_SVC_UPGRADE_PROJECTION"
        const val ACTION_DOWNGRADE_PROJECTION = "com.picxora.app.CALL_SVC_DOWNGRADE_PROJECTION"
        const val ACTION_DISCONNECT = "com.picxora.app.CALL_SVC_DISCONNECT"
        const val ACTION_STOP = "com.picxora.app.CALL_SVC_STOP"
        const val ACTION_CALL_ENDED_BROADCAST = "com.picxora.app.CALL_ENDED_BROADCAST"

        const val EXTRA_CALL_ID = "extra_call_id"
        const val EXTRA_PARTNER_NAME = "extra_partner_name"
        const val EXTRA_PARTNER_AVATAR = "extra_partner_avatar"
        const val EXTRA_IS_VIDEO = "extra_is_video"
        const val EXTRA_IS_CALLER = "extra_is_caller"

        fun start(
            context: Context,
            callId: String,
            partnerName: String,
            partnerAvatar: String,
            isVideo: Boolean,
            isCaller: Boolean
        ) {
            val intent = Intent(context, CallForegroundService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_CALL_ID, callId)
                putExtra(EXTRA_PARTNER_NAME, partnerName)
                putExtra(EXTRA_PARTNER_AVATAR, partnerAvatar)
                putExtra(EXTRA_IS_VIDEO, isVideo)
                putExtra(EXTRA_IS_CALLER, isCaller)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun setProjectionActive(context: Context, active: Boolean) {
            val intent = Intent(context, CallForegroundService::class.java).apply {
                action = if (active) ACTION_UPGRADE_PROJECTION else ACTION_DOWNGRADE_PROJECTION
            }
            runCatching { ContextCompat.startForegroundService(context, intent) }
        }

        fun stop(context: Context) {
            runCatching {
                context.stopService(Intent(context, CallForegroundService::class.java))
            }
        }
    }

    private var activeCallId: String = ""
    private var partnerName: String = "Picxora Call"
    private var partnerAvatar: String = ""
    private var isVideo: Boolean = false
    private var isCaller: Boolean = false
    private var startedAtMs: Long = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                activeCallId = intent.getStringExtra(EXTRA_CALL_ID).orEmpty()
                partnerName = intent.getStringExtra(EXTRA_PARTNER_NAME).orEmpty().ifBlank { "Picxora User" }
                partnerAvatar = intent.getStringExtra(EXTRA_PARTNER_AVATAR).orEmpty()
                isVideo = intent.getBooleanExtra(EXTRA_IS_VIDEO, false)
                isCaller = intent.getBooleanExtra(EXTRA_IS_CALLER, false)
                if (startedAtMs == 0L) startedAtMs = System.currentTimeMillis()
                promoteToForeground(includeProjection = false)
            }

            ACTION_UPGRADE_PROJECTION -> {
                promoteToForeground(includeProjection = true)
            }

            ACTION_DOWNGRADE_PROJECTION -> {
                promoteToForeground(includeProjection = false)
            }

            ACTION_DISCONNECT -> {
                val idToEnd = intent.getStringExtra(EXTRA_CALL_ID).orEmpty().ifBlank { activeCallId }
                if (idToEnd.isNotBlank() && FirebaseApp.getApps(this).isNotEmpty()) {
                    FirebaseFirestore.getInstance()
                        .collection("calls")
                        .document(idToEnd)
                        .update("status", "ended")
                }
                sendBroadcast(Intent(ACTION_CALL_ENDED_BROADCAST).setPackage(packageName))
                CallNotificationHelper.cancelIncomingCallNotification(this)
                stopForegroundCompat()
                stopSelf()
            }

            ACTION_STOP -> {
                stopForegroundCompat()
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    private fun promoteToForeground(includeProjection: Boolean) {
        CallNotificationHelper.ensureChannels(this)
        val notif = buildOngoingNotification(includeProjection)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            var fgsType = 0
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                fgsType = fgsType or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            }
            if (isVideo && ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                fgsType = fgsType or ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
            }
            if (includeProjection) {
                fgsType = fgsType or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            }
            if (fgsType != 0) {
                startForeground(CallNotificationHelper.ONGOING_NOTIF_ID, notif, fgsType)
            } else {
                startForeground(CallNotificationHelper.ONGOING_NOTIF_ID, notif)
            }
        } else {
            startForeground(CallNotificationHelper.ONGOING_NOTIF_ID, notif)
        }
    }

    private fun buildOngoingNotification(isSharingScreen: Boolean): Notification {
        val openCallIntent = CallActivity.createIntent(
            context = this,
            callId = activeCallId,
            isCaller = isCaller,
            isVideo = isVideo,
            partnerName = partnerName,
            partnerAvatar = partnerAvatar,
            acceptOnLaunch = false
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
        }
        val openPending = PendingIntent.getActivity(
            this,
            4420,
            openCallIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val disconnectIntent = Intent(this, CallForegroundService::class.java).apply {
            action = ACTION_DISCONNECT
            putExtra(EXTRA_CALL_ID, activeCallId)
        }
        val disconnectPending = PendingIntent.getService(
            this,
            4421,
            disconnectIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val title = when {
            isSharingScreen -> "Sharing Screen · $partnerName"
            isVideo -> "Picxora Video Call · $partnerName"
            else -> "Picxora Voice Call · $partnerName"
        }

        return NotificationCompat.Builder(this, CallNotificationHelper.CHANNEL_ONGOING)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText("Tap to return to call")
            .setWhen(if (startedAtMs > 0L) startedAtMs else System.currentTimeMillis())
            .setUsesChronometer(true)
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(openPending)
            .addAction(0, "Disconnect", disconnectPending)
            .build()
    }

    private fun stopForegroundCompat() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
    }
}
