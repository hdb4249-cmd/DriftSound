package com.brgvlabs.driftsound.playback

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.brgvlabs.driftsound.MainActivity
import com.brgvlabs.driftsound.R

object PlaybackControlBus {
    @Volatile
    var onStopAllRequested: (() -> Unit)? = null
}

class PlaybackService : Service() {

    companion object {
        private const val CHANNEL_ID = "driftsound_playback_channel"
        private const val NOTIFICATION_ID = 1001
        private const val MIN_NOTIFY_INTERVAL_MS = 450L
        private const val DEFAULT_WAKELOCK_TIMEOUT_MS = 4L * 60L * 60L * 1000L

        const val ACTION_UPDATE = "com.brgvlabs.driftsound.playback.ACTION_UPDATE"
        const val ACTION_STOP_ALL = "com.brgvlabs.driftsound.playback.ACTION_STOP_ALL"
        const val EXTRA_SOUND_SUMMARY = "extra_sound_summary"
        const val EXTRA_ACTIVE_COUNT = "extra_active_count"
        const val EXTRA_HOLD_WAKELOCK = "extra_hold_wakelock"

        @Volatile
        private var runningInstance: PlaybackService? = null

        @Volatile
        private var lastActiveCount: Int = 0

        @Volatile
        private var lastSummary: String = ""

        @Volatile
        private var lastHoldWakeLock: Boolean = false

        @Volatile
        private var lastNotifyElapsedMs: Long = 0L

        private val mainHandler = Handler(Looper.getMainLooper())

        @Volatile
        private var pendingFlushRunnable: Runnable? = null

        private fun cancelPendingFlush() {
            pendingFlushRunnable?.let { mainHandler.removeCallbacks(it) }
            pendingFlushRunnable = null
        }

        fun updateNotification(
            context: Context,
            activeCount: Int,
            summary: String,
            holdWakeLock: Boolean = false
        ) {
            try {
                if (activeCount <= 0) {
                    cancelPendingFlush()
                    lastActiveCount = 0
                    lastSummary = ""
                    lastHoldWakeLock = false
                    runningInstance?.releaseWakeLock()
                    context.stopService(Intent(context, PlaybackService::class.java))
                    return
                }

                val normalizedSummary = summary.takeIf { it.isNotBlank() } ?: "Playing ambient sleep mix"
                val service = runningInstance
                val now = SystemClock.elapsedRealtime()

                // Deduplicate identical state updates and cancel any stale queued flush
                if (service != null &&
                    activeCount == lastActiveCount &&
                    normalizedSummary == lastSummary &&
                    holdWakeLock == lastHoldWakeLock
                ) {
                    cancelPendingFlush()
                    return
                }

                // If the foreground service is already running, update notification in-place
                // without repeatedly calling startForegroundService()
                if (service != null) {
                    val countChanged = activeCount != lastActiveCount
                    val wakeChanged = holdWakeLock != lastHoldWakeLock
                    if (wakeChanged) {
                        service.syncWakeLock(holdWakeLock)
                        lastHoldWakeLock = holdWakeLock
                    }
                    val elapsed = now - lastNotifyElapsedMs
                    if (!countChanged && elapsed < MIN_NOTIFY_INTERVAL_MS) {
                        // Schedule a trailing flush so the final state is posted once the throttle window passes
                        cancelPendingFlush()
                        val remainingMs = (MIN_NOTIFY_INTERVAL_MS - elapsed).coerceAtLeast(16L)
                        val flush = Runnable {
                            pendingFlushRunnable = null
                            val activeService = runningInstance ?: return@Runnable
                            if (lastActiveCount <= 0) return@Runnable
                            if (normalizedSummary != lastSummary || activeCount != lastActiveCount) {
                                lastActiveCount = activeCount
                                lastSummary = normalizedSummary
                                lastNotifyElapsedMs = SystemClock.elapsedRealtime()
                                activeService.updateNotificationInPlace(activeCount, normalizedSummary)
                            }
                        }
                        pendingFlushRunnable = flush
                        mainHandler.postDelayed(flush, remainingMs)
                        return
                    }
                    cancelPendingFlush()
                    lastActiveCount = activeCount
                    lastSummary = normalizedSummary
                    lastHoldWakeLock = holdWakeLock
                    lastNotifyElapsedMs = now
                    service.updateNotificationInPlace(activeCount, normalizedSummary)
                    return
                }

                cancelPendingFlush()
                lastActiveCount = activeCount
                lastSummary = normalizedSummary
                lastHoldWakeLock = holdWakeLock
                lastNotifyElapsedMs = now

                val intent = Intent(context, PlaybackService::class.java).apply {
                    action = ACTION_UPDATE
                    putExtra(EXTRA_ACTIVE_COUNT, activeCount)
                    putExtra(EXTRA_SOUND_SUMMARY, normalizedSummary)
                    putExtra(EXTRA_HOLD_WAKELOCK, holdWakeLock)
                }
                ContextCompat.startForegroundService(context, intent)
            } catch (_: Exception) {
                // Never crash if OS restricts background service starts
            }
        }
    }

    private var wakeLock: PowerManager.WakeLock? = null

    override fun onCreate() {
        super.onCreate()
        runningInstance = this
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP_ALL) {
            PlaybackControlBus.onStopAllRequested?.invoke()
            releaseWakeLock()
            stopForegroundCompat()
            stopSelf()
            return START_NOT_STICKY
        }

        val count = intent?.getIntExtra(EXTRA_ACTIVE_COUNT, 1) ?: 1
        val summary = intent?.getStringExtra(EXTRA_SOUND_SUMMARY)?.takeIf { it.isNotBlank() }
            ?: "Playing ambient sleep mix"
        val holdWakeLock = intent?.getBooleanExtra(EXTRA_HOLD_WAKELOCK, false) ?: false

        val notification = buildNotification(count, summary)
        startForegroundCompat(notification)

        if (count <= 0) {
            releaseWakeLock()
            stopForegroundCompat()
            stopSelf()
        } else {
            syncWakeLock(holdWakeLock)
        }

        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onTaskRemoved(rootIntent: Intent?) {
        PlaybackControlBus.onStopAllRequested?.invoke()
        releaseWakeLock()
        stopForegroundCompat()
        stopSelf()
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        cancelPendingFlush()
        releaseWakeLock()
        if (runningInstance === this) {
            runningInstance = null
        }
        lastActiveCount = 0
        lastSummary = ""
        lastHoldWakeLock = false
        super.onDestroy()
    }

    private fun updateNotificationInPlace(activeCount: Int, summary: String) {
        try {
            val manager = getSystemService(NotificationManager::class.java)
            manager?.notify(NOTIFICATION_ID, buildNotification(activeCount, summary))
        } catch (_: Exception) {
        }
    }

    private fun syncWakeLock(shouldHold: Boolean) {
        if (shouldHold) {
            acquireWakeLock()
        } else {
            releaseWakeLock()
        }
    }

    private fun acquireWakeLock() {
        try {
            val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
            val existing = wakeLock
            if (existing != null && existing.isHeld) return
            val lock = existing ?: pm.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK,
                "DriftSound:PlaybackWakeLock"
            ).apply {
                setReferenceCounted(false)
                wakeLock = this
            }
            lock.acquire(DEFAULT_WAKELOCK_TIMEOUT_MS)
        } catch (_: Exception) {
        }
    }

    internal fun releaseWakeLock() {
        try {
            wakeLock?.let { lock ->
                if (lock.isHeld) {
                    lock.release()
                }
            }
        } catch (_: Exception) {
        }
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
