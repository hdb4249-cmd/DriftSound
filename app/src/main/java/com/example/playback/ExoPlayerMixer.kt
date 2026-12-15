package com.example.playback

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.example.data.model.SoundEntity
import com.example.data.network.AudioNetworkClient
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

    private val _activeMixState = MutableStateFlow<Map<String, ActiveSoundState>>(emptyMap())
    override val activeMixState: StateFlow<Map<String, ActiveSoundState>> = _activeMixState.asStateFlow()

    private val _remainingTimerSeconds = MutableStateFlow(0L)
    override val remainingTimerSeconds: StateFlow<Long> = _remainingTimerSeconds.asStateFlow()

    private val _masterFadeMultiplier = MutableStateFlow(1.0f)
    override val masterFadeMultiplier: StateFlow<Float> = _masterFadeMultiplier.asStateFlow()

    private val playerMap = mutableMapOf<String, ExoPlayer>()
    private val envelopeJobs = mutableMapOf<String, Job>()
    private val trackEnvelopeMultipliers = mutableMapOf<String, Float>()

    private var timerJob: Job? = null
    private var timerFadeMultiplier = 1.0f
    private var focusDuckMultiplier = 1.0f
    private var audioFocusRequest: AudioFocusRequest? = null
    private var externalSynthActive = false
    private var externalSynthDescription: String? = null
    private var onExternalStopAll: (() -> Unit)? = null
    private var onSleepTimerFinished: (() -> Unit)? = null
    private var onPlaybackError: ((SoundEntity) -> Unit)? = null

    private val focusChangeListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        coroutineScope.launch(Dispatchers.Main) {
            when (focusChange) {
                AudioManager.AUDIOFOCUS_LOSS -> stopAll()
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                    focusDuckMultiplier = 0.0f
                    syncEffectiveMasterMultiplier()
                }
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                    focusDuckMultiplier = 0.25f
                    syncEffectiveMasterMultiplier()
                }
                AudioManager.AUDIOFOCUS_GAIN -> {
                    focusDuckMultiplier = 1.0f
                    syncEffectiveMasterMultiplier()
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
    }

    override fun setOnExternalStopAll(callback: (() -> Unit)?) {
        onExternalStopAll = callback
    }

    override fun setOnSleepTimerFinished(callback: (() -> Unit)?) {
        onSleepTimerFinished = callback
    }

    override fun setOnPlaybackError(callback: ((SoundEntity) -> Unit)?) {
        onPlaybackError = callback
    }

    override fun setExternalSynthStatus(isActive: Boolean, description: String?) {
        externalSynthActive = isActive
        externalSynthDescription = description
        updatePlayingFlagAndFocus()
        syncForegroundService()
    }

    private fun buildPlayer(): ExoPlayer {
        val dataSourceFactory = DefaultDataSource.Factory(context, httpDataSourceFactory)
        return ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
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

        try {
            val needsLoopSmoothing = sound.source != "generated"
            trackEnvelopeMultipliers[sound.id] = 0.05f
            val player = buildPlayer().apply {
                val mediaItem = MediaItem.fromUri(Uri.fromFile(soundFile))
                setMediaItem(mediaItem)
                repeatMode = Player.REPEAT_MODE_ONE
                volume = 0.02f
                addListener(object : Player.Listener {
                    override fun onPlayerError(error: PlaybackException) {
                        coroutineScope.launch(Dispatchers.Main) {
                            stopSound(sound.id)
                            onPlaybackError?.invoke(sound)
                        }
                    }
                })
                prepare()
                play()
            }

            registerActivePlayer(sound, player, smoothLoopEdges = needsLoopSmoothing)
        } catch (_: Exception) {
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

        try {
            trackEnvelopeMultipliers[sound.id] = 0.05f
            val player = buildPlayer().apply {
                val mediaItem = MediaItem.fromUri(Uri.parse(streamUrl))
                setMediaItem(mediaItem)
                repeatMode = if (loop) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
                volume = 0.02f
                addListener(object : Player.Listener {
                    override fun onPlayerError(error: PlaybackException) {
                        coroutineScope.launch(Dispatchers.Main) {
                            stopSound(sound.id)
                            onPlaybackError?.invoke(sound)
                        }
                    }
                })
                prepare()
                play()
            }

            registerActivePlayer(sound, player, smoothLoopEdges = loop)
        } catch (_: Exception) {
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
        updatePlayingFlagAndFocus()
        syncForegroundService()
        startEnvelopeController(sound.id, player, smoothLoopEdges)
    }

    /**
     * Applies a gentle 1.0s fade-in when any track begins and softly eases remote non-DSP
     * tracks down/up at loop boundaries so looping long tracks never produces harsh cuts.
     */
    private fun startEnvelopeController(
        soundId: String,
        player: ExoPlayer,
        smoothLoopEdges: Boolean
    ) {
        envelopeJobs.remove(soundId)?.cancel()
        envelopeJobs[soundId] = coroutineScope.launch(Dispatchers.Main) {
            // Smooth 900ms startup fade-in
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
        if (!playerMap.containsKey(soundId)) return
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

        updatePlayingFlagAndFocus()
        syncForegroundService()
    }

    override fun stopAll() {
        timerJob?.cancel()
        timerJob = null
        _remainingTimerSeconds.value = 0L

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
        onExternalStopAll?.invoke()
        _isPlaying.value = false
        timerFadeMultiplier = 1.0f
        focusDuckMultiplier = 1.0f
        _masterFadeMultiplier.value = 1.0f
        abandonAudioFocus()
        syncForegroundService()
    }

    override fun startSleepTimer(minutes: Int) {
        timerJob?.cancel()
        if (minutes <= 0) {
            _remainingTimerSeconds.value = 0L
            return
        }

        val totalSeconds = minutes * 60L
        _remainingTimerSeconds.value = totalSeconds
        timerFadeMultiplier = 1.0f
        syncEffectiveMasterMultiplier()

        timerJob = coroutineScope.launch(Dispatchers.Main) {
            var secondsLeft = totalSeconds
            val fadeDurationSeconds = 30L

            while (secondsLeft > 0) {
                delay(1000)
                secondsLeft--
                _remainingTimerSeconds.value = secondsLeft

                if (secondsLeft <= fadeDurationSeconds) {
                    timerFadeMultiplier =
                        (secondsLeft.toFloat() / fadeDurationSeconds.toFloat()).coerceIn(0.0f, 1.0f)
                    syncEffectiveMasterMultiplier()
                }
            }

            onSleepTimerFinished?.invoke()
            stopAll()
        }
    }

    override fun cancelSleepTimer() {
        timerJob?.cancel()
        timerJob = null
        _remainingTimerSeconds.value = 0L
        timerFadeMultiplier = 1.0f
        syncEffectiveMasterMultiplier()
    }

    private fun syncEffectiveMasterMultiplier() {
        _masterFadeMultiplier.value = (timerFadeMultiplier * focusDuckMultiplier).coerceIn(0.0f, 1.0f)
        applyVolumesToPlayers()
    }

    private fun updatePlayingFlagAndFocus() {
        val anyPlaying = _activeMixState.value.isNotEmpty() || externalSynthActive
        _isPlaying.value = anyPlaying
        if (anyPlaying) {
            requestAudioFocus()
        } else {
            abandonAudioFocus()
        }
    }

    private fun applySinglePlayerVolume(soundId: String) {
        val state = _activeMixState.value[soundId] ?: return
        val env = trackEnvelopeMultipliers[soundId] ?: 1.0f
        val mult = _masterFadeMultiplier.value
        playerMap[soundId]?.volume = (state.volume * mult * env).coerceIn(0f, 1f)
    }

    private fun applyVolumesToPlayers() {
        _activeMixState.value.keys.forEach { id ->
            applySinglePlayerVolume(id)
        }
    }

    private fun syncForegroundService() {
        val active = _activeMixState.value.values
        val parts = mutableListOf<String>()
        if (externalSynthActive && !externalSynthDescription.isNullOrBlank()) {
            parts.add(externalSynthDescription!!)
        }
        parts.addAll(active.map { it.sound.displayName })
        PlaybackService.updateNotification(context, parts.size, parts.joinToString(" • "))
    }

    private fun requestAudioFocus() {
        val am = audioManager ?: return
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
            audioFocusRequest?.let { am.requestAudioFocus(it) }
        }
    }

    private fun abandonAudioFocus() {
        val am = audioManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            audioFocusRequest?.let { am.abandonAudioFocusRequest(it) }
        }
    }

    override fun release() {
        PlaybackControlBus.onStopAllRequested = null
        stopAll()
    }
}
