package com.brgvlabs.driftsound.playback

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.brgvlabs.driftsound.MainActivity
import com.brgvlabs.driftsound.R
import java.util.concurrent.atomic.AtomicLong

object PlaybackControlBus {
    @Volatile
    var onStopAllRequested: (() -> Unit)? = null

    @Volatile
    var onResumeRequested: (() -> Unit)? = null

    @Volatile
    var onPauseRequested: (() -> Unit)? = null
}

@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {

    companion object {
        private const val CHANNEL_ID = "driftsound_playback_channel"
        private const val NOTIFICATION_ID = 1001
        private const val MIN_NOTIFY_INTERVAL_MS = 450L
        private const val DEFAULT_WAKELOCK_TIMEOUT_MS = 12L * 60L * 60L * 1000L

        const val ACTION_UPDATE = "com.brgvlabs.driftsound.playback.ACTION_UPDATE"
        const val ACTION_STOP_ALL = "com.brgvlabs.driftsound.playback.ACTION_STOP_ALL"
        const val EXTRA_SOUND_SUMMARY = "extra_sound_summary"
        const val EXTRA_ACTIVE_COUNT = "extra_active_count"
        const val EXTRA_HOLD_WAKELOCK = "extra_hold_wakelock"
        const val EXTRA_IS_PLAYING = "extra_is_playing"
        const val EXTRA_KEEP_ALIVE_WHEN_PAUSED = "extra_keep_alive_when_paused"
        const val EXTRA_FROM_NOTIFICATION = "extra_from_notification"
        private const val EXTRA_STATE_EPOCH = "extra_state_epoch"

        private val stateEpoch = AtomicLong(0L)
        private val flushLock = Any()

        @Volatile
        private var runningInstance: PlaybackService? = null

        @Volatile
        private var lastActiveCount: Int = 0

        @Volatile
        private var lastSummary: String = ""

        @Volatile
        private var lastHoldWakeLock: Boolean = false

        @Volatile
        private var lastIsPlaying: Boolean = false

        @Volatile
        private var lastKeepAliveWhenPaused: Boolean = false

        @Volatile
        private var lastNotifyElapsedMs: Long = 0L

        private val mainHandler: Handler by lazy { Handler(Looper.getMainLooper()) }

        private var pendingFlushRunnable: Runnable? = null

        private fun cancelPendingFlush() {
            synchronized(flushLock) {
                pendingFlushRunnable?.let { mainHandler.removeCallbacks(it) }
                pendingFlushRunnable = null
            }
        }

        private fun runOnMain(block: () -> Unit) {
            if (Looper.myLooper() == Looper.getMainLooper()) {
                block()
            } else {
                mainHandler.post(block)
            }
        }

        internal fun shouldKeepAliveOnTaskRemoved(
            activeCount: Int,
            isStopping: Boolean,
            isPlaying: Boolean,
            keepAliveWhenPaused: Boolean
        ): Boolean {
            return activeCount > 0 && !isStopping && (isPlaying || keepAliveWhenPaused)
        }

        fun updateNotification(
            context: Context,
            activeCount: Int,
            summary: String,
            holdWakeLock: Boolean = false,
            isPlaying: Boolean = activeCount > 0,
            forceWakeLockRefresh: Boolean = false,
            keepAliveWhenPaused: Boolean = false
        ) {
            try {
                if (activeCount <= 0) {
                    stateEpoch.incrementAndGet()
                    cancelPendingFlush()
                    lastActiveCount = 0
                    lastSummary = ""
                    lastHoldWakeLock = false
                    lastIsPlaying = false
                    lastKeepAliveWhenPaused = false
                    val service = runningInstance
                    if (service != null) {
                        service.isStopping = true
                        if (runningInstance === service) {
                            runningInstance = null
                        }
                        val stopTargetStartId = service.latestStartId
                        runOnMain {
                            service.clearSessionAndStop(stopTargetStartId)
                        }
                    } else {
                        context.stopService(Intent(context, PlaybackService::class.java))
                    }
                    return
                }

                val defaultSummary = context.getString(R.string.notification_default_summary)
                val normalizedSummary = summary.takeIf { it.isNotBlank() } ?: defaultSummary
                val service = runningInstance
                val activeService = service?.takeIf { !it.isStopping }
                val now = SystemClock.elapsedRealtime()

                // Deduplicate identical state updates and cancel any stale queued flush
                if (activeService != null &&
                    !forceWakeLockRefresh &&
                    activeCount == lastActiveCount &&
                    normalizedSummary == lastSummary &&
                    holdWakeLock == lastHoldWakeLock &&
                    isPlaying == lastIsPlaying &&
                    keepAliveWhenPaused == lastKeepAliveWhenPaused
                ) {
                    cancelPendingFlush()
                    return
                }

                // Update running MediaSessionService in-place without repeatedly calling startForegroundService()
                if (activeService != null) {
                    val countChanged = activeCount != lastActiveCount
                    val playStateChanged = isPlaying != lastIsPlaying
                    val wakeChanged = holdWakeLock != lastHoldWakeLock
                    lastKeepAliveWhenPaused = keepAliveWhenPaused
                    if (wakeChanged || (holdWakeLock && forceWakeLockRefresh)) {
                        lastHoldWakeLock = holdWakeLock
                        runOnMain {
                            if (!holdWakeLock || (!activeService.isStopping && lastActiveCount > 0)) {
                                activeService.syncWakeLock(holdWakeLock, forceRefresh = forceWakeLockRefresh)
                            }
                        }
                    }
                    val elapsed = now - lastNotifyElapsedMs
                    if (!countChanged && !playStateChanged && elapsed < MIN_NOTIFY_INTERVAL_MS) {
                        val remainingMs = (MIN_NOTIFY_INTERVAL_MS - elapsed).coerceAtLeast(16L)
                        synchronized(flushLock) {
                            pendingFlushRunnable?.let { mainHandler.removeCallbacks(it) }
                            val flush = Runnable {
                                synchronized(flushLock) {
                                    pendingFlushRunnable = null
                                }
                                val currentService = runningInstance ?: return@Runnable
                                if (currentService.isStopping || lastActiveCount <= 0) return@Runnable
                                if (normalizedSummary != lastSummary ||
                                    activeCount != lastActiveCount ||
                                    isPlaying != lastIsPlaying
                                ) {
                                    lastActiveCount = activeCount
                                    lastSummary = normalizedSummary
                                    lastIsPlaying = isPlaying
                                    lastNotifyElapsedMs = SystemClock.elapsedRealtime()
                                    currentService.updateSessionState(activeCount, normalizedSummary, isPlaying)
                                }
                            }
                            pendingFlushRunnable = flush
                            mainHandler.postDelayed(flush, remainingMs)
                        }
                        return
                    }
                    cancelPendingFlush()
                    lastActiveCount = activeCount
                    lastSummary = normalizedSummary
                    lastHoldWakeLock = holdWakeLock
                    lastIsPlaying = isPlaying
                    lastNotifyElapsedMs = now
                    runOnMain {
                        if (!activeService.isStopping && lastActiveCount > 0) {
                            activeService.updateSessionState(activeCount, normalizedSummary, isPlaying)
                        }
                    }
                    return
                }

                cancelPendingFlush()
                lastActiveCount = activeCount
                lastSummary = normalizedSummary
                lastHoldWakeLock = holdWakeLock
                lastIsPlaying = isPlaying
                lastKeepAliveWhenPaused = keepAliveWhenPaused
                lastNotifyElapsedMs = now

                val epoch = stateEpoch.incrementAndGet()
                val intent = Intent(context, PlaybackService::class.java).apply {
                    action = ACTION_UPDATE
                    putExtra(EXTRA_ACTIVE_COUNT, activeCount)
                    putExtra(EXTRA_SOUND_SUMMARY, normalizedSummary)
                    putExtra(EXTRA_HOLD_WAKELOCK, holdWakeLock)
                    putExtra(EXTRA_IS_PLAYING, isPlaying)
                    putExtra(EXTRA_KEEP_ALIVE_WHEN_PAUSED, keepAliveWhenPaused)
                    putExtra(EXTRA_STATE_EPOCH, epoch)
                }
                ContextCompat.startForegroundService(context, intent)
            } catch (_: Exception) {
                // Never crash if OS restricts background service starts
            }
        }
    }

    @Volatile
    private var isStopping: Boolean = false

    @Volatile
    private var latestStartId: Int = -1

    private var wakeLock: PowerManager.WakeLock? = null
    private var sessionPlayer: AmbientMixSessionPlayer? = null
    private var mediaSession: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        isStopping = false
        runningInstance = this
        createNotificationChannel()

        val notificationProvider = DefaultMediaNotificationProvider.Builder(this)
            .setNotificationId(NOTIFICATION_ID)
            .setChannelId(CHANNEL_ID)
            .setChannelName(R.string.playback_channel_name)
            .build()
            .apply {
                setSmallIcon(R.drawable.ic_stat_driftsound)
            }
        setMediaNotificationProvider(notificationProvider)

        val player = AmbientMixSessionPlayer(
            looper = Looper.getMainLooper(),
            defaultTitle = getString(R.string.app_name),
            onStopRequested = {
                PlaybackControlBus.onStopAllRequested?.invoke()
            },
            onResumeRequested = {
                PlaybackControlBus.onResumeRequested?.invoke()
            },
            onPauseRequested = {
                PlaybackControlBus.onPauseRequested?.invoke()
            }
        )
        sessionPlayer = player

        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_FROM_NOTIFICATION, true)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val sessionCallback = object : MediaSession.Callback {
            override fun onConnect(
                session: MediaSession,
                controller: MediaSession.ControllerInfo
            ): MediaSession.ConnectionResult {
                val playerCommands = if (session.isMediaNotificationController(controller)) {
                    MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS.buildUpon()
                        .remove(Player.COMMAND_SEEK_TO_PREVIOUS)
                        .remove(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
                        .remove(Player.COMMAND_SEEK_TO_NEXT)
                        .remove(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
                        .remove(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM)
                        .build()
                } else {
                    MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS
                }
                return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                    .setAvailablePlayerCommands(playerCommands)
                    .build()
            }
        }

        mediaSession = MediaSession.Builder(this, player)
            .setSessionActivity(openAppIntent)
            .setCallback(sessionCallback)
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        return mediaSession
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        latestStartId = startId

        if (intent?.action == ACTION_STOP_ALL) {
            // Ensure API 26+ foreground contract is satisfied if delivered via PendingIntent.getForegroundService
            startForegroundCompat(buildNotification(1, getString(R.string.notification_default_summary)))
            PlaybackControlBus.onStopAllRequested?.invoke()
            clearSessionAndStop(startId, force = true)
            return START_NOT_STICKY
        }

        if (intent?.action == ACTION_UPDATE) {
            val count = intent.getIntExtra(EXTRA_ACTIVE_COUNT, 1)
            val summary = intent.getStringExtra(EXTRA_SOUND_SUMMARY)?.takeIf { it.isNotBlank() }
                ?: getString(R.string.notification_default_summary)
            val holdWakeLock = intent.getBooleanExtra(EXTRA_HOLD_WAKELOCK, false)
            val isPlaying = intent.getBooleanExtra(EXTRA_IS_PLAYING, count > 0)
            val keepAliveWhenPaused = intent.getBooleanExtra(EXTRA_KEEP_ALIVE_WHEN_PAUSED, false)
            val intentEpoch = intent.getLongExtra(EXTRA_STATE_EPOCH, 0L)

            // Guarantee foreground promotion immediately on API 26+ before returning from onStartCommand
            startForegroundCompat(buildNotification(count.coerceAtLeast(1), summary))

            if (count <= 0) {
                clearSessionAndStop(startId, force = true)
            } else if (intentEpoch < stateEpoch.get()) {
                // Stale start intent superseded by a later Stop or Play transition;
                // mark stopping and clear runningInstance so a concurrent update cannot
                // hijack this dying instance, and only tear down foreground state if no
                // newer start intent is already queued behind this one.
                isStopping = true
                if (runningInstance === this) {
                    runningInstance = null
                }
                if (stopSelfResult(startId)) {
                    releaseWakeLock()
                    sessionPlayer?.clearMixState()
                    stopForegroundCompat()
                }
            } else {
                isStopping = false
                runningInstance = this
                lastActiveCount = count
                lastSummary = summary
                lastHoldWakeLock = holdWakeLock
                lastIsPlaying = isPlaying
                lastKeepAliveWhenPaused = keepAliveWhenPaused
                updateSessionState(count, summary, isPlaying)
                syncWakeLock(holdWakeLock)
            }
            return START_NOT_STICKY
        }

        return super.onStartCommand(intent, flags, startId)
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Keep active playback, transient focus pauses, and active non-paused timers running when
        // clearing Recents; tear down if idle, stopping, or explicitly paused by the user.
        if (!shouldKeepAliveOnTaskRemoved(lastActiveCount, isStopping, lastIsPlaying, lastKeepAliveWhenPaused)) {
            PlaybackControlBus.onStopAllRequested?.invoke()
            clearSessionAndStop(latestStartId, force = true)
            super.onTaskRemoved(rootIntent)
        }
    }

    override fun onDestroy() {
        cancelPendingFlush()
        releaseWakeLock()
        mediaSession?.run {
            release()
        }
        mediaSession = null
        sessionPlayer?.release()
        sessionPlayer = null
        if (runningInstance === this) {
            runningInstance = null
            lastActiveCount = 0
            lastSummary = ""
            lastHoldWakeLock = false
            lastIsPlaying = false
            lastKeepAliveWhenPaused = false
        }
        super.onDestroy()
    }

    private fun updateSessionState(activeCount: Int, summary: String, isPlaying: Boolean) {
        val title = getString(R.string.notification_title, activeCount)
        sessionPlayer?.updateMixState(
            count = activeCount,
            title = title,
            summary = summary,
            playing = isPlaying
        )
        mediaSession?.let { session ->
            try {
                // Keep service foregrounded while paused transiently (e.g., phone call) so playback can resume cleanly
                onUpdateNotification(session, /* startInForegroundRequired = */ activeCount > 0)
            } catch (_: Exception) {
                updateNotificationInPlace(activeCount, summary)
            }
        }
    }

    internal fun clearSessionAndStop(targetStartId: Int = -1, force: Boolean = false) {
        if (!force && !isStopping) return
        isStopping = true
        if (runningInstance === this) {
            runningInstance = null
            lastActiveCount = 0
            lastSummary = ""
            lastHoldWakeLock = false
            lastIsPlaying = false
            lastKeepAliveWhenPaused = false
        }
        releaseWakeLock()
        sessionPlayer?.clearMixState()
        stopForegroundCompat()
        val stopId = if (targetStartId > 0) targetStartId else latestStartId
        if (stopId > 0) {
            stopSelfResult(stopId)
        } else {
            stopSelf()
        }
    }

    private fun updateNotificationInPlace(activeCount: Int, summary: String) {
        try {
            val manager = getSystemService(NotificationManager::class.java)
            manager?.notify(NOTIFICATION_ID, buildNotification(activeCount, summary))
        } catch (_: Exception) {
        }
    }

    private fun syncWakeLock(shouldHold: Boolean, forceRefresh: Boolean = false) {
        if (shouldHold) {
            acquireWakeLock(forceRefresh = forceRefresh)
        } else {
            releaseWakeLock()
        }
    }

    private fun acquireWakeLock(forceRefresh: Boolean = false) {
        try {
            val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
            val existing = wakeLock
            if (existing != null && existing.isHeld && !forceRefresh) return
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
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.playback_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.playback_channel_description)
            setShowBadge(false)
        }
        val manager = getSystemService(NotificationManager::class.java)
        manager?.createNotificationChannel(channel)
    }

    private fun buildNotification(activeCount: Int, summary: String): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_FROM_NOTIFICATION, true)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = PendingIntent.getForegroundService(
            this,
            1,
            Intent(this, PlaybackService::class.java).apply {
                action = ACTION_STOP_ALL
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_driftsound)
            .setContentTitle(getString(R.string.notification_title, activeCount))
            .setContentText(summary)
            .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(openAppIntent)
            .addAction(android.R.drawable.ic_media_pause, getString(R.string.action_stop_all), stopIntent)
            .build()
    }
}
