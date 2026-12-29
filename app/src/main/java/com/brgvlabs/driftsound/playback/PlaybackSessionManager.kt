package com.brgvlabs.driftsound.playback

import android.content.Context
import android.os.SystemClock
import com.brgvlabs.driftsound.data.db.AppDatabase
import com.brgvlabs.driftsound.data.model.SoundEntity
import com.brgvlabs.driftsound.data.model.UsageSession
import com.brgvlabs.driftsound.dsp.RealtimeNoiseSynthesizer
import com.brgvlabs.driftsound.dsp.SynthNoiseColor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.Locale

data class SynthUiState(
    val isPlaying: Boolean = false,
    val noiseColor: SynthNoiseColor = SynthNoiseColor.PINK,
    val highPassHz: Float = 60f,
    val lowPassHz: Float = 2800f,
    val volume: Float = 0.75f,
    val waveLfoEnabled: Boolean = false
)

internal class ActiveSessionMeta(
    val soundId: String,
    val soundName: String,
    val category: String,
    @Volatile var startedAtMillis: Long,
    @Volatile var activeSegmentStartElapsedMs: Long,
    @Volatile var accumulatedActiveMs: Long = 0L,
    @Volatile var isSegmentPaused: Boolean = false,
    val writeMutex: Mutex = Mutex(),
    @Volatile var sessionEpoch: Int = 0,
    @Volatile var persistedRowId: Int = 0,
    var lastPersistedDurationSeconds: Long = 0L,
    var isFinalized: Boolean = false
) {
    fun onPauseChanged(paused: Boolean, nowElapsedMs: Long) {
        if (paused && !isSegmentPaused) {
            accumulatedActiveMs += (nowElapsedMs - activeSegmentStartElapsedMs).coerceAtLeast(0L)
            isSegmentPaused = true
        } else if (!paused && isSegmentPaused) {
            activeSegmentStartElapsedMs = nowElapsedMs
            isSegmentPaused = false
        }
    }

    fun effectiveDurationSeconds(nowElapsedMs: Long): Long {
        val currentSegmentMs = if (isSegmentPaused) {
            0L
        } else {
            (nowElapsedMs - activeSegmentStartElapsedMs).coerceAtLeast(0L)
        }
        return (accumulatedActiveMs + currentSegmentMs) / 1000L
    }
}

/**
 * Process-scoped playback controller that owns the audio engines, real-time DSP synthesizer,
 * sleep timer lifecycle, and usage session logging independently of Activity/ViewModel destruction.
 */
class PlaybackSessionManager private constructor(appContext: Context) {

    companion object {
        private const val SYNTH_SESSION_ID = "dsp_realtime_synth"
        private const val MIN_LOGGED_SESSION_SECONDS = 2L
        private const val SYNTH_NOTIFY_DEBOUNCE_MS = 350L
        private const val SESSION_CHECKPOINT_INTERVAL_MS = 10L * 60L * 1000L

        @Volatile
        private var instance: PlaybackSessionManager? = null

        fun getInstance(context: Context): PlaybackSessionManager {
            return instance ?: synchronized(this) {
                instance ?: PlaybackSessionManager(context.applicationContext).also {
                    instance = it
                }
            }
        }
    }

    private val playbackScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val soundDao = AppDatabase.getInstance(appContext).soundDao()

    val playerEngine: SoundPlayerEngine = ExoPlayerMixer(appContext, playbackScope)

    @Volatile
    private var synthCreated = false
    private val noiseSynthesizer: RealtimeNoiseSynthesizer by lazy {
        synthCreated = true
        RealtimeNoiseSynthesizer().also { synth ->
            synth.onUnexpectedStop = {
                playbackScope.launch {
                    if (!synth.isRunning() && _synthState.value.isPlaying) {
                        synthNotificationDebounceJob?.cancel()
                        flushSynthSession(completedWithTimer = false)
                        synth.setTransientPaused(false)
                        _synthState.value = _synthState.value.copy(isPlaying = false)
                        playerEngine.setExternalSynthStatus(false, null)
                    }
                }
            }
        }
    }

    private val _synthState = MutableStateFlow(SynthUiState())
    val synthState: StateFlow<SynthUiState> = _synthState.asStateFlow()

    private val _sleepTimerFinishedEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
    val sleepTimerFinishedEvents: SharedFlow<Unit> = _sleepTimerFinishedEvents.asSharedFlow()

    private val _playbackErrorEvents = MutableSharedFlow<SoundEntity>(extraBufferCapacity = 8)
    val playbackErrorEvents: SharedFlow<SoundEntity> = _playbackErrorEvents.asSharedFlow()

    private val activeSessionStarts = mutableMapOf<String, ActiveSessionMeta>()
    private var synthNotificationDebounceJob: Job? = null
    private var sessionCheckpointJob: Job? = null

    @Volatile
    private var pendingTimerCompletion = false

    init {
        playerEngine.setOnExternalStopAll {
            val completedByTimer = pendingTimerCompletion
            pendingTimerCompletion = false
            flushSynthSession(completedWithTimer = completedByTimer)
            flushAllExoSessions(completedWithTimer = completedByTimer)
            synthNotificationDebounceJob?.cancel()
            if (synthCreated) {
                noiseSynthesizer.setTransientPaused(false)
                noiseSynthesizer.stop()
            }
            _synthState.value = _synthState.value.copy(isPlaying = false)
        }

        playerEngine.setOnTransientPauseChanged { paused ->
            if (synthCreated && (_synthState.value.isPlaying || !paused)) {
                noiseSynthesizer.setTransientPaused(paused)
            }
        }

        playerEngine.setOnSleepTimerFinished {
            pendingTimerCompletion = true
            _sleepTimerFinishedEvents.tryEmit(Unit)
        }

        playerEngine.setOnPlaybackError { failedSound ->
            _playbackErrorEvents.tryEmit(failedSound)
        }

        playbackScope.launch {
            playerEngine.activeMixState.collect { currentMix ->
                val nowWallMs = System.currentTimeMillis()
                val nowElapsedMs = SystemClock.elapsedRealtime()
                val currentlyPaused = playerEngine.isPaused.value
                val activeIds = currentMix.keys

                val stoppedIds = activeSessionStarts.keys
                    .filter { it != SYNTH_SESSION_ID && it !in activeIds }
                val completedByTimer = pendingTimerCompletion
                stoppedIds.forEach { stoppedId ->
                    activeSessionStarts.remove(stoppedId)?.let { meta ->
                        persistUsageSession(meta, nowElapsedMs, completedByTimer, isFinal = true)
                    }
                }
                if (activeIds.isEmpty() && !_synthState.value.isPlaying) {
                    pendingTimerCompletion = false
                }

                currentMix.forEach { (id, state) ->
                    if (!activeSessionStarts.containsKey(id)) {
                        activeSessionStarts[id] = ActiveSessionMeta(
                            soundId = state.sound.id,
                            soundName = state.sound.displayName,
                            category = state.sound.category,
                            startedAtMillis = nowWallMs,
                            activeSegmentStartElapsedMs = nowElapsedMs,
                            isSegmentPaused = currentlyPaused
                        )
                    }
                }
                syncSessionCheckpointLoop()
            }
        }

        playbackScope.launch {
            playerEngine.isPaused.collect { paused ->
                val nowElapsedMs = SystemClock.elapsedRealtime()
                activeSessionStarts.values.forEach { meta ->
                    meta.onPauseChanged(paused, nowElapsedMs)
                }
            }
        }

        playbackScope.launch {
            playerEngine.masterFadeMultiplier.collect { mult ->
                if (synthCreated) {
                    noiseSynthesizer.masterFadeMultiplier = mult
                }
            }
        }
    }

    private fun syncSessionCheckpointLoop() {
        if (activeSessionStarts.isEmpty()) {
            sessionCheckpointJob?.cancel()
            sessionCheckpointJob = null
            return
        }
        if (sessionCheckpointJob?.isActive == true) return
        sessionCheckpointJob = playbackScope.launch {
            while (activeSessionStarts.isNotEmpty()) {
                delay(SESSION_CHECKPOINT_INTERVAL_MS)
                val nowElapsedMs = SystemClock.elapsedRealtime()
                activeSessionStarts.values.toList().forEach { meta ->
                    persistUsageSession(meta, nowElapsedMs, completedWithTimer = false, isFinal = false)
                }
            }
        }
    }

    private fun persistUsageSession(
        meta: ActiveSessionMeta,
        endedAtElapsedMs: Long,
        completedWithTimer: Boolean,
        isFinal: Boolean
    ) {
        val snapshotDurationSec = meta.effectiveDurationSeconds(endedAtElapsedMs)
        val snapshotEpoch = meta.sessionEpoch
        if (snapshotDurationSec < MIN_LOGGED_SESSION_SECONDS) return
        ioScope.launch {
            withContext(NonCancellable) {
                meta.writeMutex.withLock {
                    if (meta.isFinalized || meta.sessionEpoch != snapshotEpoch) return@withLock
                    if (snapshotDurationSec < MIN_LOGGED_SESSION_SECONDS) return@withLock
                    if (!isFinal && snapshotDurationSec <= meta.lastPersistedDurationSeconds) return@withLock

                    val safeDuration = maxOf(snapshotDurationSec, meta.lastPersistedDurationSeconds)
                    runCatching {
                        val existingId = meta.persistedRowId
                        val rowId = soundDao.insertUsageSession(
                            UsageSession(
                                id = existingId,
                                soundId = meta.soundId,
                                soundName = meta.soundName,
                                category = meta.category,
                                startedAtMillis = meta.startedAtMillis,
                                durationSeconds = safeDuration,
                                completedWithTimer = isFinal && completedWithTimer
                            )
                        )
                        if (existingId == 0 && rowId > 0L) {
                            meta.persistedRowId = rowId.toInt()
                        }
                        meta.lastPersistedDurationSeconds = safeDuration
                        if (isFinal) {
                            meta.isFinalized = true
                        }
                    }
                }
            }
        }
    }

    /**
     * Resets persisted row IDs and start timestamps for all currently playing sessions inside
     * their write mutexes so clearing usage history never resurrects pre-clear durations on the
     * next checkpoint or stop.
     */
    suspend fun resetActiveSessionCheckpoints() = withContext(NonCancellable) {
        val nowWallMs = System.currentTimeMillis()
        val nowElapsedMs = SystemClock.elapsedRealtime()
        val currentlyPaused = playerEngine.isPaused.value
        val snapshot = withContext(Dispatchers.Main.immediate) {
            activeSessionStarts.values.toList()
        }
        snapshot.forEach { meta ->
            meta.writeMutex.withLock {
                if (!meta.isFinalized) {
                    meta.sessionEpoch++
                    meta.persistedRowId = 0
                    meta.lastPersistedDurationSeconds = 0L
                    meta.startedAtMillis = nowWallMs
                    meta.activeSegmentStartElapsedMs = nowElapsedMs
                    meta.accumulatedActiveMs = 0L
                    meta.isSegmentPaused = currentlyPaused
                }
            }
        }
    }

    private fun startOrRotateSynthSession(color: SynthNoiseColor) {
        val existing = activeSessionStarts[SYNTH_SESSION_ID]
        val nextName = "${color.label} Synth"
        val nextCategory = "${color.label} Noise"
        if (existing != null && existing.soundName == nextName) return
        if (existing != null) {
            flushSynthSession(completedWithTimer = false)
        }
        activeSessionStarts[SYNTH_SESSION_ID] = ActiveSessionMeta(
            soundId = SYNTH_SESSION_ID,
            soundName = nextName,
            category = nextCategory,
            startedAtMillis = System.currentTimeMillis(),
            activeSegmentStartElapsedMs = SystemClock.elapsedRealtime(),
            isSegmentPaused = playerEngine.isPaused.value
        )
        syncSessionCheckpointLoop()
    }

    private fun flushSynthSession(completedWithTimer: Boolean) {
        val meta = activeSessionStarts.remove(SYNTH_SESSION_ID) ?: return
        persistUsageSession(meta, SystemClock.elapsedRealtime(), completedWithTimer, isFinal = true)
        syncSessionCheckpointLoop()
    }

    private fun flushAllExoSessions(completedWithTimer: Boolean) {
        val nowElapsedMs = SystemClock.elapsedRealtime()
        val exoIds = activeSessionStarts.keys.filter { it != SYNTH_SESSION_ID }
        if (exoIds.isEmpty()) return
        exoIds.forEach { id ->
            activeSessionStarts.remove(id)?.let { meta ->
                persistUsageSession(meta, nowElapsedMs, completedWithTimer, isFinal = true)
            }
        }
        syncSessionCheckpointLoop()
    }

    fun toggleSynthPlayback() {
        val current = _synthState.value
        if (current.isPlaying) {
            synthNotificationDebounceJob?.cancel()
            flushSynthSession(completedWithTimer = false)
            noiseSynthesizer.setTransientPaused(false)
            noiseSynthesizer.stop()
            _synthState.value = current.copy(isPlaying = false)
            playerEngine.setExternalSynthStatus(false, null)
        } else {
            applySynthParamsToEngine(current)
            val updated = current.copy(isPlaying = true)
            _synthState.value = updated
            playerEngine.setExternalSynthStatus(true, formatSynthSummary(updated))
            noiseSynthesizer.start(startPaused = playerEngine.isTransientlyPausedForFocus())
            startOrRotateSynthSession(current.noiseColor)
        }
    }

    fun setSynthNoiseColor(color: SynthNoiseColor) {
        val updated = _synthState.value.copy(noiseColor = color)
        _synthState.value = updated
        if (synthCreated) {
            noiseSynthesizer.noiseColor = color
        }
        if (updated.isPlaying) {
            startOrRotateSynthSession(color)
            synthNotificationDebounceJob?.cancel()
            playerEngine.setExternalSynthStatus(true, formatSynthSummary(updated))
        }
    }

    fun setSynthHighPassHz(hz: Float) {
        if (!hz.isFinite()) return
        val clampedHpf = hz.coerceIn(20f, 2000f)
        val current = _synthState.value
        val adjustedLpf = current.lowPassHz.coerceAtLeast((clampedHpf * 1.25f).coerceAtLeast(200f))
        val updated = current.copy(highPassHz = clampedHpf, lowPassHz = adjustedLpf)
        _synthState.value = updated
        if (synthCreated) {
            noiseSynthesizer.highPassHz = clampedHpf
            noiseSynthesizer.lowPassHz = adjustedLpf
        }
        if (updated.isPlaying) {
            scheduleSynthNotificationUpdate()
        }
    }

    fun setSynthLowPassHz(hz: Float) {
        if (!hz.isFinite()) return
        val clampedLpf = hz.coerceIn(200f, 16000f)
        val current = _synthState.value
        val adjustedHpf = current.highPassHz.coerceAtMost((clampedLpf / 1.25f).coerceAtLeast(20f))
        val updated = current.copy(highPassHz = adjustedHpf, lowPassHz = clampedLpf)
        _synthState.value = updated
        if (synthCreated) {
            noiseSynthesizer.highPassHz = adjustedHpf
            noiseSynthesizer.lowPassHz = clampedLpf
        }
        if (updated.isPlaying) {
            scheduleSynthNotificationUpdate()
        }
    }

    fun commitSynthNotificationUpdate() {
        synthNotificationDebounceJob?.cancel()
        val current = _synthState.value
        if (current.isPlaying) {
            playerEngine.setExternalSynthStatus(true, formatSynthSummary(current))
        }
    }

    fun setSynthVolume(volume: Float) {
        if (!volume.isFinite()) return
        val clamped = volume.coerceIn(0f, 1f)
        _synthState.value = _synthState.value.copy(volume = clamped)
        if (synthCreated) {
            noiseSynthesizer.volume = clamped
        }
    }

    fun setSynthWaveLfoEnabled(enabled: Boolean) {
        _synthState.value = _synthState.value.copy(waveLfoEnabled = enabled)
        if (synthCreated) {
            noiseSynthesizer.waveLfoEnabled = enabled
        }
    }

    fun applySynthFrequencyProfile(
        color: SynthNoiseColor,
        hpfHz: Float,
        lpfHz: Float,
        autoStart: Boolean = true
    ) {
        val safeHpf = (if (hpfHz.isFinite()) hpfHz else 60f).coerceIn(20f, 2000f)
        val safeLpf = (if (lpfHz.isFinite()) lpfHz else 2800f).coerceIn((safeHpf * 1.25f).coerceAtLeast(200f), 16000f)
        val shouldPlay = autoStart || _synthState.value.isPlaying
        val updated = _synthState.value.copy(
            noiseColor = color,
            highPassHz = safeHpf,
            lowPassHz = safeLpf,
            isPlaying = shouldPlay
        )
        _synthState.value = updated
        applySynthParamsToEngine(updated)
        if (shouldPlay) {
            synthNotificationDebounceJob?.cancel()
            playerEngine.setExternalSynthStatus(true, formatSynthSummary(updated))
            val startPaused = playerEngine.isTransientlyPausedForFocus()
            if (!noiseSynthesizer.isRunning()) {
                noiseSynthesizer.start(startPaused = startPaused)
            } else {
                noiseSynthesizer.setTransientPaused(startPaused)
            }
            startOrRotateSynthSession(color)
        }
    }

    private fun scheduleSynthNotificationUpdate() {
        synthNotificationDebounceJob?.cancel()
        synthNotificationDebounceJob = playbackScope.launch {
            delay(SYNTH_NOTIFY_DEBOUNCE_MS)
            if (_synthState.value.isPlaying) {
                playerEngine.setExternalSynthStatus(true, formatSynthSummary(_synthState.value))
            }
        }
    }

    private fun applySynthParamsToEngine(state: SynthUiState) {
        noiseSynthesizer.noiseColor = state.noiseColor
        noiseSynthesizer.highPassHz = state.highPassHz
        noiseSynthesizer.lowPassHz = state.lowPassHz
        noiseSynthesizer.volume = state.volume
        noiseSynthesizer.waveLfoEnabled = state.waveLfoEnabled
        noiseSynthesizer.masterFadeMultiplier = playerEngine.masterFadeMultiplier.value
    }

    private fun formatSynthSummary(state: SynthUiState): String {
        return "${state.noiseColor.label} Synth (${formatHz(state.highPassHz)}–${formatHz(state.lowPassHz)})"
    }

    private fun formatHz(hz: Float): String {
        return if (hz >= 1000f) {
            String.format(Locale.US, "%.1fkHz", hz / 1000f)
        } else {
            "${hz.toInt()}Hz"
        }
    }
}
