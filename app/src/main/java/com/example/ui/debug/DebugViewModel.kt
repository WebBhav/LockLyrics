package com.example.ui.debug

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.lyrics.LyricsRepository
import com.example.data.lyrics.LyricsResult
import com.example.data.lyrics.SongOffsetRepository
import com.example.data.media.ControlsRepository
import com.example.data.media.NowPlayingRepository
import com.example.data.media.PlaybackCapabilities
import com.example.data.model.NowPlaying
import com.example.data.settings.AppSettings
import com.example.data.settings.SettingsRepository
import com.example.domain.lyrics.CleanedTrackMetadata
import com.example.domain.lyrics.TitleCleaner
import com.example.domain.sync.LyricLineNavigator
import com.example.domain.sync.SyncEngine
import com.example.domain.sync.SyncState
import com.example.service.LyricsForegroundService
import com.example.util.PermissionHelper
import com.example.util.PermissionSnapshot
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class DebugUiState(
    val permissions: PermissionSnapshot = PermissionSnapshot(),
    val isListenerConnected: Boolean = false,
    val isForegroundServiceRunning: Boolean = false,
    val nowPlaying: NowPlaying = NowPlaying.Empty,
    val settings: AppSettings = AppSettings(),
    val cleanedMetadata: CleanedTrackMetadata? = null,
    val lyricsResult: LyricsResult = LyricsResult.Idle,
    val syncState: SyncState = SyncState(),
    val capabilities: PlaybackCapabilities = PlaybackCapabilities(),
    val cachedLyricsCount: Int = 0,
)

class DebugViewModel(
    private val nowPlayingRepository: NowPlayingRepository,
    private val controlsRepository: ControlsRepository,
    private val settingsRepository: SettingsRepository,
    private val lyricsRepository: LyricsRepository,
    private val songOffsetRepository: SongOffsetRepository,
    private val syncEngine: SyncEngine,
) : ViewModel() {

    private val _permissions = MutableStateFlow(PermissionSnapshot())

    private val serviceStatusFlow = combine(
        nowPlayingRepository.isListenerConnected,
        nowPlayingRepository.isForegroundServiceRunning,
        controlsRepository.capabilities,
    ) { connected, running, caps ->
        ServiceBundle(connected, running, caps)
    }

    private data class ServiceBundle(
        val isConnected: Boolean,
        val isServiceRunning: Boolean,
        val capabilities: PlaybackCapabilities,
    )

    val uiState: StateFlow<DebugUiState> = combine(
        _permissions,
        serviceStatusFlow,
        syncEngine.syncState,
        settingsRepository.settings,
        lyricsRepository.cachedCount,
    ) { permissions, service, syncState, settings, cachedCount ->
        val track = syncState.nowPlaying
        DebugUiState(
            permissions = permissions,
            isListenerConnected = service.isConnected,
            isForegroundServiceRunning = service.isServiceRunning,
            nowPlaying = track,
            settings = settings,
            cleanedMetadata = if (track.hasTrack) {
                TitleCleaner.clean(track.title, track.artist, track.album)
            } else {
                null
            },
            lyricsResult = syncState.lyricsResult,
            syncState = syncState,
            capabilities = service.capabilities,
            cachedLyricsCount = cachedCount,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = DebugUiState(),
    )

    fun refreshPermissions(context: Context) {
        _permissions.value = PermissionHelper.checkAll(context)
        PermissionHelper.requestListenerRebindIfGranted(context)
    }

    fun setCurrentSongOffsetMs(offsetMs: Int) {
        val songKey = syncEngine.syncState.value.songKey
        if (songKey.isBlank()) return
        viewModelScope.launch {
            songOffsetRepository.setOffsetMs(songKey, offsetMs)
        }
    }

    fun adjustCurrentSongOffsetMs(deltaMs: Int) {
        val state = syncEngine.syncState.value
        if (state.songKey.isBlank()) return
        viewModelScope.launch {
            songOffsetRepository.setOffsetMs(state.songKey, state.offsetMs + deltaMs)
        }
    }

    fun resetCurrentSongOffsetMs() {
        val songKey = syncEngine.syncState.value.songKey
        if (songKey.isBlank()) return
        viewModelScope.launch {
            songOffsetRepository.resetOffsetMs(songKey)
        }
    }

    fun togglePlayPause() {
        controlsRepository.togglePlayPause(syncEngine.syncState.value.nowPlaying.isPlaying)
    }

    fun skipToPrevious() {
        controlsRepository.skipToPrevious()
    }

    fun skipToNext() {
        controlsRepository.skipToNext()
    }

    fun seekBackward10s() {
        val state = syncEngine.syncState.value
        controlsRepository.seekBy(
            deltaMs = -10_000L,
            currentPositionMs = state.estimatedPositionMs,
            durationMs = state.nowPlaying.durationMs,
        )
    }

    fun seekForward10s() {
        val state = syncEngine.syncState.value
        controlsRepository.seekBy(
            deltaMs = 10_000L,
            currentPositionMs = state.estimatedPositionMs,
            durationMs = state.nowPlaying.durationMs,
        )
    }

    fun seekTo(positionMs: Long) {
        val duration = syncEngine.syncState.value.nowPlaying.durationMs
        val clamped = if (duration > 0L) {
            positionMs.coerceIn(0L, duration)
        } else {
            positionMs.coerceAtLeast(0L)
        }
        controlsRepository.seekTo(clamped)
    }

    fun seekToPreviousLyricLine() {
        val state = syncEngine.syncState.value
        val target = LyricLineNavigator.previousLineSeekTargetMs(
            lines = state.lines,
            currentIndex = state.currentIndex,
            songOffsetMs = state.offsetMs,
        )
        if (target != null) {
            controlsRepository.seekTo(target)
        }
    }

    fun seekToNextLyricLine() {
        val state = syncEngine.syncState.value
        val target = LyricLineNavigator.nextLineSeekTargetMs(
            lines = state.lines,
            currentIndex = state.currentIndex,
            songOffsetMs = state.offsetMs,
        )
        if (target != null) {
            controlsRepository.seekTo(target)
        }
    }

    fun setOngoingNotificationEnabled(context: Context, enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setOngoingNotificationEnabled(enabled)
            val lockScreenEnabled = uiState.value.settings.lockScreenActivityEnabled
            if (enabled || lockScreenEnabled) {
                if (syncEngine.syncState.value.nowPlaying.isPlaying &&
                    !nowPlayingRepository.isForegroundServiceRunning.value
                ) {
                    LyricsForegroundService.start(context)
                }
            } else {
                LyricsForegroundService.stop(context)
            }
        }
    }

    fun toggleForegroundService(context: Context) {
        if (nowPlayingRepository.isForegroundServiceRunning.value) {
            LyricsForegroundService.stop(context)
        } else {
            LyricsForegroundService.start(context)
        }
    }

    fun clearLyricsCache() {
        viewModelScope.launch {
            lyricsRepository.clearCache()
            syncEngine.refetchCurrentTrack()
        }
    }

    fun refetchLyrics() {
        syncEngine.retryCurrentTrack()
    }

    fun retryCurrentSongLyrics() {
        syncEngine.retryCurrentTrack()
    }

    companion object {
        fun factory(
            nowPlayingRepository: NowPlayingRepository,
            controlsRepository: ControlsRepository,
            settingsRepository: SettingsRepository,
            lyricsRepository: LyricsRepository,
            songOffsetRepository: SongOffsetRepository,
            syncEngine: SyncEngine,
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return DebugViewModel(
                    nowPlayingRepository = nowPlayingRepository,
                    controlsRepository = controlsRepository,
                    settingsRepository = settingsRepository,
                    lyricsRepository = lyricsRepository,
                    songOffsetRepository = songOffsetRepository,
                    syncEngine = syncEngine,
                ) as T
            }
        }
    }
}
