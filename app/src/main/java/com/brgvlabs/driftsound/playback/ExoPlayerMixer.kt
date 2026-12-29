package com.brgvlabs.driftsound.playback

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.brgvlabs.driftsound.data.model.SoundEntity
import com.brgvlabs.driftsound.data.network.AudioNetworkClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File

class ExoPlayerMixer(
    private val context: Context,
    private val coroutineScope: CoroutineScope
) : SoundPlayerEngine {

    companion object {
        const val MAX_CONCURRENT_SOUNDS = 4
        private const val LOOP_FADE_MS = 1800L
        private const val PAUSE_RAMP_MS = 180L
        private const val PAUSE_RAMP_STEPS = 6

        internal fun shouldHoldPlaybackWakeLock(
            externalSynthActive: Boolean,
            isActivelyPlaying: Boolean,
            remainingTimerSeconds: Long,
            pauseTimerWhenAudioPaused: Boolean
        ): Boolean {
            val timerCountingDown = remainingTimerSeconds > 0L && (!pauseTimerWhenAudioPaused || isActivelyPlaying)
            return (externalSynthActive && isActivelyPlaying) || timerCountingDown
        }
    }

    private val audioManager: AudioManager? by lazy {
        context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    }

    private val httpDataSourceFactory: DefaultHttpDataSource.Factory by lazy {
        DefaultHttpDataSource.Factory()
            .setUserAgent(AudioNetworkClient.USER_AGENT)
            .setAllowCrossProtocolRedirects(false)
            .setConnectTimeoutMs(10_000)
            .setReadTimeoutMs(15_000)
    }

    private val _isPlaying = MutableStateFlow(false)
    override val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _isPaused = MutableStateFlow(false)
    override val isPaused: StateFlow<Boolean> = _isPaused.asStateFlow()

    private val _isTransientlyPaused = MutableStateFlow(false)
    override val isTransientlyPaused: StateFlow<Boolean> = _isTransientlyPaused.asStateFlow()

    private val _activeMixState = MutableStateFlow<Map<String, ActiveSoundState>>(emptyMap())
    override val activeMixState: StateFlow<Map<String, ActiveSoundState>> = _activeMixState.asStateFlow()

    private val _remainingTimerSeconds = MutableStateFlow(0L)
    override val remainingTimerSeconds: StateFlow<Long> = _remainingTimerSeconds.asStateFlow()

    private val _masterFadeMultiplier = MutableStateFlow(1.0f)
    override val masterFadeMultiplier: StateFlow<Float> = _masterFadeMultiplier.asStateFlow()

    private val _userMasterVolume = MutableStateFlow(1.0f)
    override val userMasterVolume: StateFlow<Float> = _userMasterVolume.asStateFlow()

    private val playerMap = mutableMapOf<String, ExoPlayer>()
    private val envelopeJobs = mutableMapOf<String, Job>()
    private val trackEnvelopeMultipliers = mutableMapOf<String, Float>()

    private enum class FocusRequestOutcome {
        GRANTED,
        ALREADY_GRANTED,
        DELAYED,
        FAILED
    }

    private var timerJob: Job? = null
    private var pauseFadeJob: Job? = null
    private var timerFadeOutMs = 30_000L
    private var pauseTimerWhenAudioPaused = true
    private var activeTimerRemainingMs = 0L
    private var timerDeadlineElapsedMs = 0L
    private var timerFadeMultiplier = 1.0f
    private var focusDuckMultiplier = 1.0f
    private var pauseFadeMultiplier = 1.0f
    private var audioFocusRequest: AudioFocusRequest? = null
    private var hasAudioFocus = false
    private var hasDelayedFocusRequest = false
    private var pausedForTransientFocus = false
    private var pausedByUser = false
    private var noisyReceiverRegistered = false

    private var externalSynthActive = false
    private var externalSynthDescription: String? = null
    private var onExternalStopAll: (() -> Unit)? = null
    private var onTransientPauseChanged: ((Boolean) -> Unit)? = null
    private var onSleepTimerFinished: (() -> Unit)? = null
    private var onPlaybackError: ((SoundEntity) -> Unit)? = null

    private fun syncPausedFlags() {
        _isTransientlyPaused.value = pausedForTransientFocus
        _isPaused.value = pausedByUser || pausedForTransientFocus
    }

    private val becomingNoisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
                coroutineScope.launch(Dispatchers.Main) {
                    stopAll()
                }
            }
        }
    }

    private val focusChangeListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        coroutineScope.launch(Dispatchers.Main) {
            when (focusChange) {
                AudioManager.AUDIOFOCUS_LOSS -> stopAll()
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                    pauseFadeJob?.cancel()
                    pauseFadeJob = null
                    pauseFadeMultiplier = 1.0f
                    pausedForTransientFocus = true
                    focusDuckMultiplier = 0.0f
                    syncPausedFlags()
                    playerMap.values.forEach { player ->
                        try {
                            player.pause()
                        } catch (_: Exception) {
                        }
                    }
                    onTransientPauseChanged?.invoke(true)
                    syncEffectiveMasterMultiplier()
                    syncForegroundService()
                }
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                    focusDuckMultiplier = 0.25f
                    syncEffectiveMasterMultiplier()
                }
                AudioManager.AUDIOFOCUS_GAIN -> {
                    hasAudioFocus = true
                    hasDelayedFocusRequest = false
                    val wasPaused = pausedForTransientFocus
                    if (wasPaused && !pausedByUser) {
                        pauseFadeJob?.cancel()
                        pauseFadeJob = null
                        pauseFadeMultiplier = 0.0f
                        pausedForTransientFocus = false
                        syncPausedFlags()
                        syncEffectiveMasterMultiplier()
                        playerMap.values.forEach { player ->
                            try {
                                player.play()
                            } catch (_: Exception) {
                            }
                        }
                        onTransientPauseChanged?.invoke(false)
                        startResumeFadeIn()
                    } else if (wasPaused) {
                        pausedForTransientFocus = false
                        syncPausedFlags()
                    }
                    focusDuckMultiplier = 1.0f
                    syncEffectiveMasterMultiplier()
                    if (wasPaused && !pausedByUser) {
                        syncForegroundService()
                    }
                }
            }
        }
    }

    init {
        PlaybackControlBus.onStopAllRequested = {
            coroutineScope.launch(Dispatchers.Main) {
                stopAll()
            }
        }
        PlaybackControlBus.onResumeRequested = {
            coroutineScope.launch(Dispatchers.Main) {
                resumeFromTransientPause()
            }
        }
        PlaybackControlBus.onPauseRequested = {
            coroutineScope.launch(Dispatchers.Main) {
                pauseAll()
            }
        }
    }

    override fun setOnExternalStopAll(callback: (() -> Unit)?) {
        onExternalStopAll = callback
    }

    override fun setOnTransientPauseChanged(callback: ((Boolean) -> Unit)?) {
        onTransientPauseChanged = callback
    }

    override fun setOnSleepTimerFinished(callback: (() -> Unit)?) {
        onSleepTimerFinished = callback
    }

    override fun setOnPlaybackError(callback: ((SoundEntity) -> Unit)?) {
        onPlaybackError = callback
    }

    override fun isTransientlyPausedForFocus(): Boolean = pausedForTransientFocus || pausedByUser

    override fun setExternalSynthStatus(isActive: Boolean, description: String?) {
        val stateChanged = externalSynthActive != isActive
        val descChanged = externalSynthDescription != description
        externalSynthActive = isActive
        externalSynthDescription = description
        if (stateChanged) {
            if (isActive) {
                prepareFocusForStart()
                updatePlayingFlagAndFocus(requestFocusIfMissing = false)
            } else {
                if (_activeMixState.value.isEmpty()) {
                    clearSleepTimerInternal()
                }
                updatePlayingFlagAndFocus()
            }
        }
        if (stateChanged || descChanged) {
            syncForegroundService()
        }
    }

    private fun buildPlayer(isRemote: Boolean): ExoPlayer {
        val dataSourceFactory = DefaultDataSource.Factory(context, httpDataSourceFactory)
        val media3AudioAttributes = androidx.media3.common.AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()
        return ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
            .setAudioAttributes(media3AudioAttributes, /* handleAudioFocus = */ false)
            .setHandleAudioBecomingNoisy(false)
            .setWakeMode(if (isRemote) C.WAKE_MODE_NETWORK else C.WAKE_MODE_LOCAL)
            .build()
    }

    override fun toggleSound(sound: SoundEntity, soundFile: File) {
        if (!soundFile.exists() || soundFile.length() <= 0L) {
            onPlaybackError?.invoke(sound)
            return
        }

        if (_activeMixState.value.containsKey(sound.id)) {
            stopSound(sound.id)
            return
        }

        evictIfAtCapacity()

        var createdPlayer: ExoPlayer? = null
        try {
            val focusOutcome = prepareFocusForStart()
            val shouldPlayImmediately = focusOutcome == FocusRequestOutcome.GRANTED ||
                focusOutcome == FocusRequestOutcome.ALREADY_GRANTED
            val needsLoopSmoothing = sound.source != "generated"
            trackEnvelopeMultipliers[sound.id] = 0.05f
            val player = buildPlayer(isRemote = false).also { createdPlayer = it }
            player.apply {
                val mediaItem = MediaItem.fromUri(Uri.fromFile(soundFile))
                setMediaItem(mediaItem)
                repeatMode = Player.REPEAT_MODE_ONE
                volume = 0.02f
                addListener(object : Player.Listener {
                    override fun onPlayerError(error: PlaybackException) {
                        coroutineScope.launch(Dispatchers.Main) {
                            if (playerMap[sound.id] !== player) return@launch
                            stopSound(sound.id)
                            onPlaybackError?.invoke(sound)
                        }
                    }
                })
                prepare()
                if (shouldPlayImmediately) {
                    play()
                }
            }

            registerActivePlayer(sound, player, smoothLoopEdges = needsLoopSmoothing)
        } catch (_: Exception) {
            if (createdPlayer != null && playerMap[sound.id] !== createdPlayer) {
                try {
                    createdPlayer?.release()
                } catch (_: Exception) {
                }
            }
            stopSound(sound.id)
            onPlaybackError?.invoke(sound)
        }
    }

    override fun toggleLiveStream(sound: SoundEntity, streamUrl: String) {
        toggleRemoteStream(sound, streamUrl, loop = false)
    }

    override fun toggleRemoteStream(sound: SoundEntity, streamUrl: String, loop: Boolean) {
        if (streamUrl.isBlank()) {
            onPlaybackError?.invoke(sound)
            return
        }

        if (_activeMixState.value.containsKey(sound.id)) {
            stopSound(sound.id)
            return
        }

        evictIfAtCapacity()

        var createdPlayer: ExoPlayer? = null
        try {
            val focusOutcome = prepareFocusForStart()
            val shouldPlayImmediately = focusOutcome == FocusRequestOutcome.GRANTED ||
                focusOutcome == FocusRequestOutcome.ALREADY_GRANTED
            trackEnvelopeMultipliers[sound.id] = 0.05f
            val player = buildPlayer(isRemote = true).also { createdPlayer = it }
            player.apply {
                val mediaItem = MediaItem.fromUri(Uri.parse(streamUrl))
                setMediaItem(mediaItem)
                repeatMode = if (loop) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
                volume = 0.02f
                addListener(object : Player.Listener {
                    override fun onPlayerError(error: PlaybackException) {
                        coroutineScope.launch(Dispatchers.Main) {
                            if (playerMap[sound.id] !== player) return@launch
                            stopSound(sound.id)
                            onPlaybackError?.invoke(sound)
                        }
                    }
                })
                prepare()
                if (shouldPlayImmediately) {
                    play()
                }
            }

            registerActivePlayer(sound, player, smoothLoopEdges = loop)
        } catch (_: Exception) {
            if (createdPlayer != null && playerMap[sound.id] !== createdPlayer) {
                try {
                    createdPlayer?.release()
                } catch (_: Exception) {
                }
            }
            stopSound(sound.id)
            onPlaybackError?.invoke(sound)
        }
    }

    private fun evictIfAtCapacity() {
        if (_activeMixState.value.size >= MAX_CONCURRENT_SOUNDS) {
            val oldestId = _activeMixState.value.keys.firstOrNull()
            if (oldestId != null) {
                stopSound(oldestId)
            }
        }
    }

    private fun registerActivePlayer(
        sound: SoundEntity,
        player: ExoPlayer,
        smoothLoopEdges: Boolean
    ) {
        playerMap[sound.id] = player
        val updatedMap = _activeMixState.value.toMutableMap()
        updatedMap[sound.id] = ActiveSoundState(
            sound = sound,
            volume = sound.defaultVolume,
            isPlaying = true
        )
        _activeMixState.value = updatedMap
        updatePlayingFlagAndFocus(requestFocusIfMissing = false)
        syncForegroundService()
        startEnvelopeController(sound.id, player, smoothLoopEdges)
    }

    private fun prepareFocusForStart(): FocusRequestOutcome {
        if (pausedForTransientFocus || pausedByUser) {
            hasAudioFocus = false
            hasDelayedFocusRequest = false
        }
        val outcome = requestAudioFocusIfNeeded()
        applyFocusOutcome(outcome)
        return outcome
    }

    override fun setMasterVolume(volume: Float) {
        if (!volume.isFinite()) return
        _userMasterVolume.value = volume.coerceIn(0.0f, 1.0f)
        syncEffectiveMasterMultiplier()
    }

    override fun pauseAll() {
        val hasActiveAudio = _activeMixState.value.isNotEmpty() || externalSynthActive
        if (!hasActiveAudio || pausedByUser) return
        pausedByUser = true
        syncPausedFlags()
        syncForegroundService()
        pauseFadeJob?.cancel()
        val startMult = pauseFadeMultiplier.coerceIn(0f, 1f)
        pauseFadeJob = coroutineScope.launch(Dispatchers.Main) {
            for (step in 1..PAUSE_RAMP_STEPS) {
                if (!isActive || !pausedByUser) return@launch
                pauseFadeMultiplier = (startMult * (1f - step.toFloat() / PAUSE_RAMP_STEPS.toFloat())).coerceIn(0f, 1f)
                syncEffectiveMasterMultiplier()
                delay(PAUSE_RAMP_MS / PAUSE_RAMP_STEPS)
            }
            if (!isActive || !pausedByUser) return@launch
            pauseFadeMultiplier = 0f
            syncEffectiveMasterMultiplier()
            playerMap.values.forEach { player ->
                try {
                    player.pause()
                } catch (_: Exception) {
                }
            }
            onTransientPauseChanged?.invoke(true)
            abandonAudioFocus()
            syncForegroundService()
            pauseFadeJob = null
        }
    }

    private fun startResumeFadeIn() {
        pauseFadeJob?.cancel()
        pauseFadeMultiplier = 0f
        syncEffectiveMasterMultiplier()
        pauseFadeJob = coroutineScope.launch(Dispatchers.Main) {
            for (step in 1..PAUSE_RAMP_STEPS) {
                if (!isActive || pausedByUser || pausedForTransientFocus) return@launch
                pauseFadeMultiplier = (step.toFloat() / PAUSE_RAMP_STEPS.toFloat()).coerceIn(0f, 1f)
                syncEffectiveMasterMultiplier()
                delay(PAUSE_RAMP_MS / PAUSE_RAMP_STEPS)
            }
            if (!isActive || pausedByUser || pausedForTransientFocus) return@launch
            pauseFadeMultiplier = 1f
            syncEffectiveMasterMultiplier()
            pauseFadeJob = null
        }
    }

    override fun resumeAll() {
        resumeFromTransientPause()
    }

    private fun resumeFromTransientPause() {
        val hasActiveAudio = _activeMixState.value.isNotEmpty() || externalSynthActive
        if (!hasActiveAudio || (!pausedForTransientFocus && !pausedByUser)) return
        val outcome = prepareFocusForStart()
        if (outcome == FocusRequestOutcome.GRANTED || outcome == FocusRequestOutcome.ALREADY_GRANTED) {
            syncForegroundService()
        }
    }

    private fun applyFocusOutcome(outcome: FocusRequestOutcome) {
        when (outcome) {
            FocusRequestOutcome.GRANTED -> {
                if (pausedForTransientFocus || pausedByUser || focusDuckMultiplier < 1.0f || pauseFadeMultiplier < 1.0f) {
                    pauseFadeJob?.cancel()
                    pauseFadeJob = null
                    pausedForTransientFocus = false
                    pausedByUser = false
                    focusDuckMultiplier = 1.0f
                    pauseFadeMultiplier = 0.0f
                    syncPausedFlags()
                    syncEffectiveMasterMultiplier()
                    onTransientPauseChanged?.invoke(false)
                    playerMap.values.forEach { existingPlayer ->
                        try {
                            existingPlayer.play()
                        } catch (_: Exception) {
                        }
                    }
                    startResumeFadeIn()
                }
            }
            FocusRequestOutcome.ALREADY_GRANTED -> Unit
            FocusRequestOutcome.DELAYED, FocusRequestOutcome.FAILED -> {
                pauseFadeJob?.cancel()
                pauseFadeJob = null
                pauseFadeMultiplier = 1.0f
                pausedForTransientFocus = true
                focusDuckMultiplier = 0.0f
                syncPausedFlags()
                playerMap.values.forEach { existingPlayer ->
                    try {
                        existingPlayer.pause()
                    } catch (_: Exception) {
                    }
                }
                onTransientPauseChanged?.invoke(true)
                syncEffectiveMasterMultiplier()
            }
        }
    }

    /**
     * Waits for playback readiness, then applies a gentle 900ms fade-in and softly eases
     * remote non-DSP tracks down/up at loop boundaries so looping never produces harsh cuts.
     */
    private fun startEnvelopeController(
        soundId: String,
        player: ExoPlayer,
        smoothLoopEdges: Boolean
    ) {
        envelopeJobs.remove(soundId)?.cancel()
        envelopeJobs[soundId] = coroutineScope.launch(Dispatchers.Main) {
            // Wait until the stream/file is actually ready so buffered remote audio fades in cleanly
            while (
                isActive &&
                playerMap[soundId] === player &&
                player.playbackState != Player.STATE_READY &&
                player.playbackState != Player.STATE_ENDED &&
                player.playbackState != Player.STATE_IDLE
            ) {
                delay(40L)
            }
            if (!isActive || playerMap[soundId] !== player || player.playbackState != Player.STATE_READY) {
                return@launch
            }

            val fadeSteps = 15
            for (step in 1..fadeSteps) {
                if (!isActive || playerMap[soundId] !== player) return@launch
                trackEnvelopeMultipliers[soundId] = (step.toFloat() / fadeSteps.toFloat()).coerceIn(0f, 1f)
                applySinglePlayerVolume(soundId)
                delay(60L)
            }
            trackEnvelopeMultipliers[soundId] = 1.0f
            applySinglePlayerVolume(soundId)

            if (!smoothLoopEdges) return@launch

            // Softly taper volume near the start and end of repeating remote tracks
            while (isActive && playerMap[soundId] === player) {
                val duration = player.duration
                if (duration > LOOP_FADE_MS * 3 && player.isPlaying) {
                    val pos = player.currentPosition
                    val remaining = (duration - pos).coerceAtLeast(0L)
                    val mult = when {
                        remaining < LOOP_FADE_MS -> (remaining.toFloat() / LOOP_FADE_MS.toFloat()).coerceIn(0.08f, 1f)
                        pos < LOOP_FADE_MS -> (pos.toFloat() / LOOP_FADE_MS.toFloat()).coerceIn(0.08f, 1f)
                        else -> 1.0f
                    }
                    if (trackEnvelopeMultipliers[soundId] != mult) {
                        trackEnvelopeMultipliers[soundId] = mult
                        applySinglePlayerVolume(soundId)
                    }
                }
                delay(120L)
            }
        }
    }

    override fun setSoundVolume(soundId: String, volume: Float) {
        if (!playerMap.containsKey(soundId) || !volume.isFinite()) return
        val clampedVolume = volume.coerceIn(0.0f, 1.0f)

        val currentMap = _activeMixState.value.toMutableMap()
        currentMap[soundId]?.let { currentState ->
            currentMap[soundId] = currentState.copy(volume = clampedVolume)
            _activeMixState.value = currentMap
        }
        applySinglePlayerVolume(soundId)
    }

    override fun stopSound(soundId: String) {
        envelopeJobs.remove(soundId)?.cancel()
        trackEnvelopeMultipliers.remove(soundId)
        playerMap.remove(soundId)?.let { player ->
            try {
                player.stop()
                player.release()
            } catch (_: Exception) {
            }
        }

        val currentMap = _activeMixState.value.toMutableMap()
        currentMap.remove(soundId)
        _activeMixState.value = currentMap

        if (currentMap.isEmpty() && !externalSynthActive) {
            clearSleepTimerInternal()
        }
        updatePlayingFlagAndFocus()
        syncForegroundService()
    }

    override fun clearTracksForMixSwitch() {
        envelopeJobs.values.forEach { it.cancel() }
        envelopeJobs.clear()
        trackEnvelopeMultipliers.clear()

        playerMap.values.forEach { player ->
            try {
                player.stop()
                player.release()
            } catch (_: Exception) {
            }
        }
        playerMap.clear()
        _activeMixState.value = emptyMap()
        if (!externalSynthActive) {
            _isPlaying.value = false
        }
        syncForegroundService()
    }

    override fun stopAll() {
        timerJob?.cancel()
        timerJob = null
        activeTimerRemainingMs = 0L
        timerDeadlineElapsedMs = 0L
        _remainingTimerSeconds.value = 0L

        pauseFadeJob?.cancel()
        pauseFadeJob = null
        pauseFadeMultiplier = 1.0f

        envelopeJobs.values.forEach { it.cancel() }
        envelopeJobs.clear()
        trackEnvelopeMultipliers.clear()

        playerMap.values.forEach { player ->
            try {
                player.stop()
                player.release()
            } catch (_: Exception) {
            }
        }
        playerMap.clear()
        _activeMixState.value = emptyMap()
        externalSynthActive = false
        externalSynthDescription = null
        pausedForTransientFocus = false
        pausedByUser = false
        syncPausedFlags()
        onTransientPauseChanged?.invoke(false)
        onExternalStopAll?.invoke()
        _isPlaying.value = false
        timerFadeMultiplier = 1.0f
        focusDuckMultiplier = 1.0f
        _masterFadeMultiplier.value = _userMasterVolume.value.coerceIn(0.0f, 1.0f)
        unregisterNoisyReceiver()
        abandonAudioFocus()
        syncForegroundService()
    }

    override fun startSleepTimer(minutes: Int) {
        timerJob?.cancel()
        if (minutes <= 0) {
            clearSleepTimerInternal()
            syncForegroundService()
            return
        }

        val totalSeconds = minutes * 60L
        activeTimerRemainingMs = totalSeconds * 1000L
        timerDeadlineElapsedMs = SystemClock.elapsedRealtime() + activeTimerRemainingMs
        _remainingTimerSeconds.value = totalSeconds
        timerFadeMultiplier = 1.0f
        syncEffectiveMasterMultiplier()
        syncForegroundService(forceWakeLockRefresh = true)

        timerJob = coroutineScope.launch(Dispatchers.Main) {
            while (isActive) {
                if (pauseTimerWhenAudioPaused && (pausedByUser || pausedForTransientFocus)) {
                    timerDeadlineElapsedMs = SystemClock.elapsedRealtime() + activeTimerRemainingMs
                    delay(400L)
                    continue
                }

                val remainingMs = (timerDeadlineElapsedMs - SystemClock.elapsedRealtime()).coerceAtLeast(0L)
                activeTimerRemainingMs = remainingMs
                val secondsLeft = (remainingMs + 999L) / 1000L
                if (_remainingTimerSeconds.value != secondsLeft) {
                    _remainingTimerSeconds.value = secondsLeft
                }

                val fadeMs = timerFadeOutMs.coerceAtLeast(1000L)
                val nextFade = if (remainingMs <= fadeMs) {
                    (remainingMs.toFloat() / fadeMs.toFloat()).coerceIn(0.0f, 1.0f)
                } else {
                    1.0f
                }
                if (timerFadeMultiplier != nextFade) {
                    timerFadeMultiplier = nextFade
                    syncEffectiveMasterMultiplier()
                }

                if (remainingMs <= 0L) {
                    break
                }
                delay(minOf(500L, remainingMs))
            }

            if (isActive) {
                onSleepTimerFinished?.invoke()
                stopAll()
            }
        }
    }

    override fun extendSleepTimer(additionalMinutes: Int) {
        if (additionalMinutes <= 0) return
        if (timerJob?.isActive != true || activeTimerRemainingMs <= 0L) {
            startSleepTimer(additionalMinutes)
            return
        }
        val extraMs = additionalMinutes * 60_000L
        activeTimerRemainingMs += extraMs
        timerDeadlineElapsedMs = SystemClock.elapsedRealtime() + activeTimerRemainingMs
        _remainingTimerSeconds.value = (activeTimerRemainingMs + 999L) / 1000L
        if (activeTimerRemainingMs > timerFadeOutMs) {
            timerFadeMultiplier = 1.0f
            syncEffectiveMasterMultiplier()
        }
        syncForegroundService(forceWakeLockRefresh = true)
    }

    override fun setTimerFadeOutSeconds(seconds: Int) {
        timerFadeOutMs = seconds.coerceIn(15, 120) * 1000L
    }

    override fun setPauseTimerWhenAudioPaused(enabled: Boolean) {
        val wasPaused = pauseTimerWhenAudioPaused && (pausedByUser || pausedForTransientFocus)
        pauseTimerWhenAudioPaused = enabled
        if (wasPaused && !enabled && activeTimerRemainingMs > 0L) {
            timerDeadlineElapsedMs = SystemClock.elapsedRealtime() + activeTimerRemainingMs
        }
        syncForegroundService(forceWakeLockRefresh = !enabled && activeTimerRemainingMs > 0L)
    }

    override fun cancelSleepTimer() {
        clearSleepTimerInternal()
        syncForegroundService()
    }

    private fun clearSleepTimerInternal() {
        timerJob?.cancel()
        timerJob = null
        activeTimerRemainingMs = 0L
        timerDeadlineElapsedMs = 0L
        _remainingTimerSeconds.value = 0L
        timerFadeMultiplier = 1.0f
        syncEffectiveMasterMultiplier()
    }

    private fun syncEffectiveMasterMultiplier() {
        _masterFadeMultiplier.value = (
            timerFadeMultiplier *
                focusDuckMultiplier *
                pauseFadeMultiplier *
                _userMasterVolume.value
            ).coerceIn(0.0f, 1.0f)
        applyVolumesToPlayers()
    }

    private fun updatePlayingFlagAndFocus(requestFocusIfMissing: Boolean = true) {
        val anyPlaying = _activeMixState.value.isNotEmpty() || externalSynthActive
        val wasPlaying = _isPlaying.value
        _isPlaying.value = anyPlaying
        if (anyPlaying && !wasPlaying) {
            if (requestFocusIfMissing) {
                applyFocusOutcome(requestAudioFocusIfNeeded())
            }
            registerNoisyReceiver()
        } else if (!anyPlaying && wasPlaying) {
            pausedForTransientFocus = false
            pausedByUser = false
            syncPausedFlags()
            onTransientPauseChanged?.invoke(false)
            unregisterNoisyReceiver()
            abandonAudioFocus()
        } else if (anyPlaying && requestFocusIfMissing && !hasAudioFocus && !hasDelayedFocusRequest && !pausedByUser) {
            applyFocusOutcome(requestAudioFocusIfNeeded())
        }
    }

    private fun applySinglePlayerVolume(soundId: String) {
        val state = _activeMixState.value[soundId] ?: return
        val env = trackEnvelopeMultipliers[soundId] ?: 1.0f
        val mult = _masterFadeMultiplier.value
        val targetVol = state.volume * mult * env
        playerMap[soundId]?.volume = if (targetVol.isFinite()) targetVol.coerceIn(0f, 1f) else 0f
    }

    private fun applyVolumesToPlayers() {
        _activeMixState.value.keys.forEach { id ->
            applySinglePlayerVolume(id)
        }
    }

    private fun syncForegroundService(forceWakeLockRefresh: Boolean = false) {
        val active = _activeMixState.value.values
        val parts = mutableListOf<String>()
        val synthDesc = externalSynthDescription
        if (externalSynthActive && !synthDesc.isNullOrBlank()) {
            parts.add(synthDesc)
        }
        parts.addAll(active.map { it.sound.displayName })
        val isActivelyPlaying = parts.isNotEmpty() && !pausedForTransientFocus && !pausedByUser
        val remainingSec = _remainingTimerSeconds.value
        val needsWakeLock = shouldHoldPlaybackWakeLock(
            externalSynthActive = externalSynthActive,
            isActivelyPlaying = isActivelyPlaying,
            remainingTimerSeconds = remainingSec,
            pauseTimerWhenAudioPaused = pauseTimerWhenAudioPaused
        )
        val keepAliveWhenPaused = pausedForTransientFocus || (remainingSec > 0L && !pauseTimerWhenAudioPaused)
        PlaybackService.updateNotification(
            context = context,
            activeCount = parts.size,
            summary = parts.joinToString(" • "),
            holdWakeLock = needsWakeLock,
            isPlaying = isActivelyPlaying,
            forceWakeLockRefresh = forceWakeLockRefresh,
            keepAliveWhenPaused = keepAliveWhenPaused
        )
    }

    private fun registerNoisyReceiver() {
        if (noisyReceiverRegistered) return
        try {
            ContextCompat.registerReceiver(
                context,
                becomingNoisyReceiver,
                IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
            noisyReceiverRegistered = true
        } catch (_: Exception) {
        }
    }

    private fun unregisterNoisyReceiver() {
        if (!noisyReceiverRegistered) return
        try {
            context.unregisterReceiver(becomingNoisyReceiver)
        } catch (_: Exception) {
        } finally {
            noisyReceiverRegistered = false
        }
    }

    private fun requestAudioFocusIfNeeded(): FocusRequestOutcome {
        if (hasAudioFocus) return FocusRequestOutcome.ALREADY_GRANTED
        if (hasDelayedFocusRequest) return FocusRequestOutcome.DELAYED
        val am = audioManager ?: return FocusRequestOutcome.GRANTED
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            if (audioFocusRequest == null) {
                audioFocusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build()
                    )
                    .setOnAudioFocusChangeListener(focusChangeListener)
                    .setAcceptsDelayedFocusGain(true)
                    .build()
            }
            val result = try {
                audioFocusRequest?.let { am.requestAudioFocus(it) }
            } catch (_: Exception) {
                hasAudioFocus = false
                hasDelayedFocusRequest = false
                return FocusRequestOutcome.FAILED
            }
            return when (result) {
                AudioManager.AUDIOFOCUS_REQUEST_GRANTED -> {
                    hasAudioFocus = true
                    hasDelayedFocusRequest = false
                    FocusRequestOutcome.GRANTED
                }
                AudioManager.AUDIOFOCUS_REQUEST_DELAYED -> {
                    hasAudioFocus = false
                    hasDelayedFocusRequest = true
                    FocusRequestOutcome.DELAYED
                }
                else -> {
                    hasAudioFocus = false
                    hasDelayedFocusRequest = false
                    FocusRequestOutcome.FAILED
                }
            }
        }
        return FocusRequestOutcome.GRANTED
    }

    private fun abandonAudioFocus() {
        if (!hasAudioFocus && !hasDelayedFocusRequest) return
        val am = audioManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                audioFocusRequest?.let { am.abandonAudioFocusRequest(it) }
            } catch (_: Exception) {
            }
        }
        hasAudioFocus = false
        hasDelayedFocusRequest = false
    }

    override fun release() {
        PlaybackControlBus.onStopAllRequested = null
        PlaybackControlBus.onResumeRequested = null
        PlaybackControlBus.onPauseRequested = null
        stopAll()
    }
}
