package com.brgvlabs.driftsound.playback

import com.brgvlabs.driftsound.data.model.SoundEntity
import kotlinx.coroutines.flow.StateFlow
import java.io.File

/**
 * Interface for background audio engine.
 * Decouples Compose UI / ViewModels from Android Media3 / ExoPlayer specifics.
 */
interface SoundPlayerEngine {
    val isPlaying: StateFlow<Boolean>
    val activeMixState: StateFlow<Map<String, ActiveSoundState>>
    val remainingTimerSeconds: StateFlow<Long>
    val masterFadeMultiplier: StateFlow<Float>

    fun toggleSound(sound: SoundEntity, soundFile: File)
    fun toggleLiveStream(sound: SoundEntity, streamUrl: String)
    fun toggleRemoteStream(sound: SoundEntity, streamUrl: String, loop: Boolean = true)
    fun setSoundVolume(soundId: String, volume: Float)
    fun stopSound(soundId: String)
    fun stopAll()
    fun startSleepTimer(minutes: Int)
    fun cancelSleepTimer()
    fun setExternalSynthStatus(isActive: Boolean, description: String?)
    fun isTransientlyPausedForFocus(): Boolean = false
    fun setOnExternalStopAll(callback: (() -> Unit)?)
    fun setOnTransientPauseChanged(callback: ((Boolean) -> Unit)?)
    fun setOnSleepTimerFinished(callback: (() -> Unit)?)
    fun setOnPlaybackError(callback: ((SoundEntity) -> Unit)?)
    fun release()
}

data class ActiveSoundState(
    val sound: SoundEntity,
    val volume: Float,
    val isPlaying: Boolean
)
