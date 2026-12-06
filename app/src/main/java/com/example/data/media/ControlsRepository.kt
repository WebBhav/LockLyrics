package com.example.data.media

import android.media.session.MediaController
import android.media.session.PlaybackState
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class PlaybackCapabilities(
    val hasActiveController: Boolean = false,
    val canPlay: Boolean = false,
    val canPause: Boolean = false,
    val canSkipToNext: Boolean = false,
    val canSkipToPrevious: Boolean = false,
    val canSeekTo: Boolean = false,
) {
    val canPlayPause: Boolean
        get() = canPlay || canPause
}

/**
 * Wraps the active [MediaController.TransportControls] exposed by [NowPlayingListenerService]
 * and publishes supported [PlaybackState] action capabilities.
 */
class ControlsRepository {

    @Volatile
    private var activeController: MediaController? = null

    private val _capabilities = MutableStateFlow(PlaybackCapabilities())
    val capabilities: StateFlow<PlaybackCapabilities> = _capabilities.asStateFlow()

    fun setActiveController(controller: MediaController?) {
        activeController = controller
        updateCapabilities(controller?.playbackState)
    }

    fun updateCapabilities(playbackState: PlaybackState?) {
        val controller = activeController
        if (controller == null) {
            _capabilities.value = PlaybackCapabilities()
            return
        }
        val actions = playbackState?.actions ?: 0L
        val hasPlayPause = (actions and PlaybackState.ACTION_PLAY_PAUSE) != 0L
        _capabilities.value = PlaybackCapabilities(
            hasActiveController = true,
            canPlay = hasPlayPause || (actions and PlaybackState.ACTION_PLAY) != 0L,
            canPause = hasPlayPause || (actions and PlaybackState.ACTION_PAUSE) != 0L,
            canSkipToNext = (actions and PlaybackState.ACTION_SKIP_TO_NEXT) != 0L,
            canSkipToPrevious = (actions and PlaybackState.ACTION_SKIP_TO_PREVIOUS) != 0L,
            canSeekTo = (actions and PlaybackState.ACTION_SEEK_TO) != 0L,
        )
    }

    fun play(): Boolean = dispatch("play") { it.transportControls.play() }

    fun pause(): Boolean = dispatch("pause") { it.transportControls.pause() }

    fun togglePlayPause(isCurrentlyPlaying: Boolean): Boolean {
        return if (isCurrentlyPlaying) pause() else play()
    }

    fun skipToNext(): Boolean {
        if (!_capabilities.value.canSkipToNext) return false
        return dispatch("skipToNext") { it.transportControls.skipToNext() }
    }

    fun skipToPrevious(): Boolean {
        if (!_capabilities.value.canSkipToPrevious) return false
        return dispatch("skipToPrevious") { it.transportControls.skipToPrevious() }
    }

    fun seekTo(positionMs: Long): Boolean {
        if (!_capabilities.value.canSeekTo) return false
        val clamped = positionMs.coerceAtLeast(0L)
        return dispatch("seekTo($clamped)") { it.transportControls.seekTo(clamped) }
    }

    fun seekBy(deltaMs: Long, currentPositionMs: Long, durationMs: Long): Boolean {
        val raw = (currentPositionMs + deltaMs).coerceAtLeast(0L)
        val clamped = if (durationMs > 0L) raw.coerceAtMost(durationMs) else raw
        return seekTo(clamped)
    }

    private fun dispatch(actionName: String, block: (MediaController) -> Unit): Boolean {
        val controller = activeController ?: return false
        return runCatching {
            block(controller)
            true
        }.onFailure { err ->
            Log.w(TAG, "Transport control $actionName failed", err)
        }.getOrDefault(false)
    }

    companion object {
        private const val TAG = "ControlsRepository"
    }
}
