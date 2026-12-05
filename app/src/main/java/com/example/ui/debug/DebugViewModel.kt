package com.example.ui.debug

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.lyrics.LyricsRepository
import com.example.data.lyrics.LyricsResult
import com.example.data.media.NowPlayingRepository
import com.example.data.model.NowPlaying
import com.example.data.settings.AppSettings
import com.example.data.settings.SettingsRepository
import com.example.domain.lyrics.CleanedTrackMetadata
import com.example.domain.lyrics.TitleCleaner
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
    val livePositionMs: Long = 0L,
    val settings: AppSettings = AppSettings(),
    val cleanedMetadata: CleanedTrackMetadata? = null,
    val lyricsResult: LyricsResult = LyricsResult.Idle,
    val syncState: SyncState = SyncState(),
    val cachedLyricsCount: Int = 0,
)

class DebugViewModel(
    private val nowPlayingRepository: NowPlayingRepository,
    private val settingsRepository: SettingsRepository,
    private val lyricsRepository: LyricsRepository,
    private val syncEngine: SyncEngine,
) : ViewModel() {

    private val _permissions = MutableStateFlow(PermissionSnapshot())

    private val serviceStatusFlow = combine(
        nowPlayingRepository.isListenerConnected,
        nowPlayingRepository.isForegroundServiceRunning,
    ) { connected, running -> connected to running }

    val uiState: StateFlow<DebugUiState> = combine(
        _permissions,
        serviceStatusFlow,
        syncEngine.syncState,
        settingsRepository.settings,
        lyricsRepository.cachedCount,
    ) { permissions, (isConnected, isServiceRunning), syncState, settings, cachedCount ->
        val track = syncState.nowPlaying
        DebugUiState(
            permissions = permissions,
            isListenerConnected = isConnected,
            isForegroundServiceRunning = isServiceRunning,
            nowPlaying = track,
            livePositionMs = syncState.estimatedPositionMs,
            settings = settings,
            cleanedMetadata = if (track.hasTrack) {
                TitleCleaner.clean(track.title, track.artist, track.album)
            } else {
                null
            },
            lyricsResult = syncState.lyricsResult,
            syncState = syncState,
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

    fun setOffsetMs(offsetMs: Int) {
        viewModelScope.launch {
            settingsRepository.setOffsetMs(offsetMs)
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
        syncEngine.refetchCurrentTrack()
    }

    companion object {
        fun factory(
            nowPlayingRepository: NowPlayingRepository,
            settingsRepository: SettingsRepository,
            lyricsRepository: LyricsRepository,
            syncEngine: SyncEngine,
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return DebugViewModel(
                    nowPlayingRepository = nowPlayingRepository,
                    settingsRepository = settingsRepository,
                    lyricsRepository = lyricsRepository,
                    syncEngine = syncEngine,
                ) as T
            }
        }
    }
}
