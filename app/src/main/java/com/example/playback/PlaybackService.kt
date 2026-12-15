package com.example.playback

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R

object PlaybackControlBus {
    var onStopAllRequested: (() -> Unit)? = null
}

class PlaybackService : Service() {

    companion object {
        private const val CHANNEL_ID = "driftsound_playback_channel"
        private const val NOTIFICATION_ID = 1001
        const val ACTION_UPDATE = "com.example.playback.ACTION_UPDATE"
        const val ACTION_STOP_ALL = "com.example.playback.ACTION_STOP_ALL"
        const val EXTRA_SOUND_SUMMARY = "extra_sound_summary"
        const val EXTRA_ACTIVE_COUNT = "extra_active_count"

        fun updateNotification(context: Context, activeCount: Int, summary: String) {
            try {
                if (activeCount <= 0) {
                    context.stopService(Intent(context, PlaybackService::class.java))
                    return
                }
                val intent = Intent(context, PlaybackService::class.java).apply {
                    action = ACTION_UPDATE
                    putExtra(EXTRA_ACTIVE_COUNT, activeCount)
                    putExtra(EXTRA_SOUND_SUMMARY, summary)
                }
                ContextCompat.startForegroundService(context, intent)
            } catch (_: Exception) {
                // Never crash if OS restricts background service starts
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP_ALL) {
            PlaybackControlBus.onStopAllRequested?.invoke()
            stopForegroundCompat()
            stopSelf()
            return START_NOT_STICKY
        }

        val count = intent?.getIntExtra(EXTRA_ACTIVE_COUNT, 1) ?: 1
        val summary = intent?.getStringExtra(EXTRA_SOUND_SUMMARY)?.takeIf { it.isNotBlank() }
            ?: "Playing ambient sleep mix"

        val notification = buildNotification(count, summary)
        startForegroundCompat(notification)

        if (count <= 0) {
            stopForegroundCompat()
            stopSelf()
        }

        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onTaskRemoved(rootIntent: Intent?) {
        PlaybackControlBus.onStopAllRequested?.invoke()
        stopForegroundCompat()
        stopSelf()
        super.onTaskRemoved(rootIntent)
    }

    private fun startForegroundCompat(notification: Notification) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (_: Exception) {
            // Safe guard against ForegroundServiceStartNotAllowedException
        }
    }

    private fun stopForegroundCompat() {
        try {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } catch (_: Exception) {
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Ambient Sound Playback",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Controls active DriftSound sleep mixes"
                setShowBadge(false)
            }
            val manager = getSystemService(NotificationManager::class.java)
            manager?.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(activeCount: Int, summary: String): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, PlaybackService::class.java).apply {
                action = ACTION_STOP_ALL
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_driftsound)
            .setContentTitle("DriftSound • $activeCount active")
            .setContentText(summary)
            .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(openAppIntent)
            .addAction(android.R.drawable.ic_media_pause, "Stop All", stopIntent)
            .build()
    }
}
