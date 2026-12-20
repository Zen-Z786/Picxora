package com.picxora.app.media

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import com.google.firebase.FirebaseApp
import com.google.firebase.firestore.FirebaseFirestore
import com.picxora.app.CallActivity
import com.picxora.app.R
import com.picxora.app.data.model.CallSessionDto

object CallNotificationHelper {
    const val CHANNEL_INCOMING = "picxora_incoming_call"
    const val CHANNEL_ONGOING = "picxora_active_call"
    const val INCOMING_NOTIF_ID = 4401
    const val ONGOING_NOTIF_ID = 4402

    const val ACTION_DISCONNECT_INCOMING = "com.picxora.app.ACTION_DISCONNECT_INCOMING"
    const val EXTRA_CALL_ID = "extra_call_id"

    @Volatile
    private var ringtone: Ringtone? = null

    @Volatile
    private var currentIncomingCallId: String? = null

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        if (nm.getNotificationChannel(CHANNEL_INCOMING) == null) {
            val soundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            val audioAttrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            val incomingChannel = NotificationChannel(
                CHANNEL_INCOMING,
                "Incoming Calls",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Alerts for incoming Picxora voice and video calls"
                setSound(soundUri, audioAttrs)
                enableVibration(true)
                vibrationPattern = longArrayOf(0, 600, 400, 600)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
            nm.createNotificationChannel(incomingChannel)
        }

        if (nm.getNotificationChannel(CHANNEL_ONGOING) == null) {
            val ongoingChannel = NotificationChannel(
                CHANNEL_ONGOING,
                "Active Calls",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Ongoing Picxora call controls"
                setSound(null, null)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
            nm.createNotificationChannel(ongoingChannel)
        }
    }

    fun showIncomingCallNotification(context: Context, call: CallSessionDto) {
        if (call.id.isBlank()) return
        ensureChannels(context)
        val appCtx = context.applicationContext
        val isVideo = call.callType == "video"
        val callerName = call.callerName.ifBlank { "Picxora User" }

        val fullScreenIntent = CallActivity.createIntent(
            context = appCtx,
            callId = call.id,
            isCaller = false,
            isVideo = isVideo,
            partnerName = callerName,
            partnerAvatar = call.callerAvatar,
            acceptOnLaunch = false
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }

        val fullScreenPending = PendingIntent.getActivity(
            appCtx,
            4410,
            fullScreenIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val acceptIntent = CallActivity.createIntent(
            context = appCtx,
            callId = call.id,
            isCaller = false,
            isVideo = isVideo,
            partnerName = callerName,
            partnerAvatar = call.callerAvatar,
            acceptOnLaunch = true
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }

        val acceptPending = PendingIntent.getActivity(
            appCtx,
            4411,
            acceptIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val disconnectIntent = Intent(appCtx, CallActionReceiver::class.java).apply {
            action = ACTION_DISCONNECT_INCOMING
            putExtra(EXTRA_CALL_ID, call.id)
        }
        val disconnectPending = PendingIntent.getBroadcast(
            appCtx,
            4412,
            disconnectIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val title = if (isVideo) "Incoming Video Call" else "Incoming Voice Call"
        val notif = NotificationCompat.Builder(appCtx, CHANNEL_INCOMING)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(callerName)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .setContentIntent(fullScreenPending)
            .setFullScreenIntent(fullScreenPending, true)
            .addAction(0, "Disconnect", disconnectPending)
            .addAction(0, "Accept", acceptPending)
            .build()

        val nm = appCtx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(INCOMING_NOTIF_ID, notif)

        if (currentIncomingCallId != call.id) {
            currentIncomingCallId = call.id
            startIncomingRingtone(appCtx)
        }
    }

    fun cancelIncomingCallNotification(context: Context) {
        currentIncomingCallId = null
        stopIncomingRingtone(context)
        val nm = context.applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.cancel(INCOMING_NOTIF_ID)
    }

    fun cancelOngoingCallNotification(context: Context) {
        val nm = context.applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.cancel(ONGOING_NOTIF_ID)
    }

    fun cancelAllCallNotifications(context: Context) {
        cancelIncomingCallNotification(context)
        cancelOngoingCallNotification(context)
    }

    @Synchronized
    fun startIncomingRingtone(context: Context) {
        val appCtx = context.applicationContext
        runCatching {
            if (ringtone == null) {
                val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                    ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                ringtone = RingtoneManager.getRingtone(appCtx, uri)?.apply {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        isLooping = true
                    }
                    audioAttributes = AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                }
            }
            if (ringtone?.isPlaying == false) {
                ringtone?.play()
            }
        }
        runCatching {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (appCtx.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                appCtx.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            val pattern = longArrayOf(0, 600, 500, 600)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator?.vibrate(VibrationEffect.createWaveform(pattern, 0))
            } else {
                @Suppress("DEPRECATION")
                vibrator?.vibrate(pattern, 0)
            }
        }
    }

    @Synchronized
    fun stopIncomingRingtone(context: Context) {
        val appCtx = context.applicationContext
        runCatching {
            ringtone?.stop()
            ringtone = null
        }
        runCatching {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (appCtx.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                appCtx.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            vibrator?.cancel()
        }
    }
}

class CallActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == CallNotificationHelper.ACTION_DISCONNECT_INCOMING) {
            val callId = intent.getStringExtra(CallNotificationHelper.EXTRA_CALL_ID).orEmpty()
            CallNotificationHelper.cancelAllCallNotifications(context)
            CallForegroundService.stop(context)
            context.sendBroadcast(Intent(CallForegroundService.ACTION_CALL_ENDED_BROADCAST).setPackage(context.packageName))
            if (callId.isNotBlank() && FirebaseApp.getApps(context).isNotEmpty()) {
                val pending = goAsync()
                FirebaseFirestore.getInstance()
                    .collection("calls")
                    .document(callId)
                    .update("status", "declined")
                    .addOnCompleteListener {
                        pending.finish()
                    }
            }
        }
    }
}
