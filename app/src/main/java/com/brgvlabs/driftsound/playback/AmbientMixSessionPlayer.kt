package com.brgvlabs.driftsound.playback

import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

/**
 * Lightweight Media3 [Player] bridge that exposes DriftSound's multi-track
 * ExoPlayer mixer and real-time DSP noise synthesizer as a single system MediaSession.
 */
@OptIn(UnstableApi::class)
class AmbientMixSessionPlayer(
    looper: Looper,
    private val defaultTitle: String,
    private val onStopRequested: () -> Unit,
    private val onResumeRequested: () -> Unit = {},
    private val onPauseRequested: () -> Unit = onStopRequested
) : SimpleBasePlayer(looper) {

    private var activeCount: Int = 0
    private var mixTitle: String = defaultTitle
    private var mixSummary: String = ""
    private var isMixPlaying: Boolean = false

    fun updateMixState(
        count: Int,
        title: String,
        summary: String,
        playing: Boolean = count > 0
    ) {
        val safeCount = count.coerceAtLeast(0)
        val safePlaying = playing && safeCount > 0
        val changed = activeCount != safeCount ||
            mixTitle != title ||
            mixSummary != summary ||
            isMixPlaying != safePlaying
        activeCount = safeCount
        mixTitle = title
        mixSummary = summary
        isMixPlaying = safePlaying
        if (changed) {
            invalidateState()
        }
    }

    fun clearMixState() {
        updateMixState(
            count = 0,
            title = defaultTitle,
            summary = "",
            playing = false
        )
    }

    override fun getState(): State {
        val commands = Player.Commands.Builder()
            .add(Player.COMMAND_PLAY_PAUSE)
            .add(Player.COMMAND_STOP)
            .add(Player.COMMAND_GET_CURRENT_MEDIA_ITEM)
            .add(Player.COMMAND_GET_METADATA)
            .add(Player.COMMAND_GET_TIMELINE)
            .build()

        val builder = State.Builder()
            .setAvailableCommands(commands)

        if (activeCount > 0) {
            val resolvedTitle = mixSummary.ifBlank { mixTitle }
            val metadata = MediaMetadata.Builder()
                .setTitle(resolvedTitle)
                .setArtist(mixTitle)
                .setDisplayTitle(resolvedTitle)
                .setIsBrowsable(false)
                .setIsPlayable(true)
                .setMediaType(MediaMetadata.MEDIA_TYPE_MIXED)
                .build()

            val mediaItem = MediaItem.Builder()
                .setMediaId(ACTIVE_MIX_MEDIA_ID)
                .setMediaMetadata(metadata)
                .build()

            val mediaItemData = MediaItemData.Builder(ACTIVE_MIX_MEDIA_ID)
                .setMediaItem(mediaItem)
                .setMediaMetadata(metadata)
                .setIsSeekable(false)
                .setIsDynamic(true)
                .build()

            builder
                .setPlaylist(listOf(mediaItemData))
                .setCurrentMediaItemIndex(0)
                .setPlaybackState(Player.STATE_READY)
                .setPlayWhenReady(isMixPlaying, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
        } else {
            builder
                .setPlaylist(emptyList())
                .setPlaybackState(Player.STATE_IDLE)
                .setPlayWhenReady(false, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
        }

        return builder.build()
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        if (!playWhenReady) {
            onPauseRequested()
        } else if (activeCount > 0 && !isMixPlaying) {
            onResumeRequested()
        }
        return Futures.immediateVoidFuture()
    }

    override fun handleStop(): ListenableFuture<*> {
        onStopRequested()
        clearMixState()
        return Futures.immediateVoidFuture()
    }

    companion object {
        private const val ACTIVE_MIX_MEDIA_ID = "driftsound_active_mix"
    }
}
