package com.example.ui.settings

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.lyrics.LyricsRepository
import com.example.data.media.NowPlayingRepository
import com.example.data.settings.AppSettings
import com.example.data.settings.SettingsRepository
import com.example.data.settings.ThemeMode
import com.example.domain.sync.SyncEngine
import com.example.service.LyricsForegroundService
import com.example.util.PermissionHelper
import com.example.util.PermissionSnapshot
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class SettingsUiState(
    val settings: AppSettings = AppSettings(),
    val permissions: PermissionSnapshot = PermissionSnapshot(),
    val installedApps: List<AppEntry> = emptyList(),
    val isLoadingApps: Boolean = true,
    val searchQuery: String = "",
    val showAllInstalledApps: Boolean = false,
    val cachedLyricsCount: Int = 0,
) {
    val visibleApps: List<AppEntry>
        get() {
            val query = searchQuery.trim().lowercase()
            return installedApps.filter { app ->
                val matchesSearch = if (query.isEmpty()) {
                    true
                } else {
                    app.label.lowercase().contains(query) || app.packageName.lowercase().contains(query)
                }
                val matchesFilter = if (showAllInstalledApps || query.isNotEmpty()) {
                    true
                } else {
                    app.isLikelyMusicApp || app.wasDetected || app.packageName in settings.allowedPackages
                }
                matchesSearch && matchesFilter
            }
        }
}

class SettingsViewModel(
    private val settingsRepository: SettingsRepository,
    private val nowPlayingRepository: NowPlayingRepository,
    private val lyricsRepository: LyricsRepository,
    private val syncEngine: SyncEngine,
) : ViewModel() {

    private val _permissions = MutableStateFlow(PermissionSnapshot())
    private val _installedApps = MutableStateFlow<List<AppEntry>>(emptyList())
    private val _isLoadingApps = MutableStateFlow(true)
    private val _searchQuery = MutableStateFlow("")
    private val _showAllApps = MutableStateFlow(false)

    private val filterInputs = combine(
        _installedApps,
        _isLoadingApps,
        _searchQuery,
        _showAllApps,
    ) { apps, loading, query, showAll ->
        FilterBundle(apps, loading, query, showAll)
    }

    private data class FilterBundle(
        val apps: List<AppEntry>,
        val isLoading: Boolean,
        val searchQuery: String,
        val showAll: Boolean,
    )

    val uiState: StateFlow<SettingsUiState> = combine(
        settingsRepository.settings,
        _permissions,
        filterInputs,
        lyricsRepository.cachedCount,
    ) { settings, permissions, filters, cachedCount ->
        SettingsUiState(
            settings = settings,
            permissions = permissions,
            installedApps = filters.apps,
            isLoadingApps = filters.isLoading,
            searchQuery = filters.searchQuery,
            showAllInstalledApps = filters.showAll,
            cachedLyricsCount = cachedCount,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = SettingsUiState(),
    )

    fun refreshPermissionsAndApps(context: Context) {
        _permissions.value = PermissionHelper.checkAll(context)
        viewModelScope.launch {
            _isLoadingApps.value = _installedApps.value.isEmpty()
            val detected = nowPlayingRepository.detectedMediaPackages.value
            val allowed = uiState.value.settings.allowedPackages
            _installedApps.value = InstalledAppsLoader.loadApps(
                context = context,
                detectedPackages = detected,
                allowedPackages = allowed,
            )
            _isLoadingApps.value = false
        }
    }

    fun setLockScreenActivityEnabled(context: Context, enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setLockScreenActivityEnabled(enabled)
            syncServiceState(
                context = context,
                lockScreenEnabled = enabled,
                ongoingEnabled = uiState.value.settings.ongoingNotificationEnabled,
            )
        }
    }

    fun setOngoingNotificationEnabled(context: Context, enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setOngoingNotificationEnabled(enabled)
            syncServiceState(
                context = context,
                lockScreenEnabled = uiState.value.settings.lockScreenActivityEnabled,
                ongoingEnabled = enabled,
            )
        }
    }

    fun setOffsetMs(offsetMs: Int) {
        viewModelScope.launch {
            settingsRepository.setOffsetMs(offsetMs)
        }
    }

    fun setFontSizeSp(fontSizeSp: Float) {
        viewModelScope.launch {
            settingsRepository.setFontSizeSp(fontSizeSp)
        }
    }

    fun setThemeMode(themeMode: ThemeMode) {
        viewModelScope.launch {
            settingsRepository.setThemeMode(themeMode)
        }
    }

    fun toggleAllowedPackage(packageName: String) {
        viewModelScope.launch {
            val current = uiState.value.settings.allowedPackages
            val updated = if (packageName in current) {
                current - packageName
            } else {
                current + packageName
            }
            settingsRepository.setAllowedPackages(updated)
        }
    }

    fun allowAllApps() {
        viewModelScope.launch {
            settingsRepository.setAllowedPackages(emptySet())
        }
    }

    fun setSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun setShowAllInstalledApps(showAll: Boolean) {
        _showAllApps.value = showAll
    }

    fun clearLyricsCache() {
        viewModelScope.launch {
            lyricsRepository.clearCache()
            syncEngine.refetchCurrentTrack()
        }
    }

    private fun syncServiceState(
        context: Context,
        lockScreenEnabled: Boolean,
        ongoingEnabled: Boolean,
    ) {
        val anyEnabled = lockScreenEnabled || ongoingEnabled
        if (anyEnabled) {
            if (syncEngine.syncState.value.nowPlaying.isPlaying &&
                !nowPlayingRepository.isForegroundServiceRunning.value
            ) {
                LyricsForegroundService.start(context)
            }
        } else {
            LyricsForegroundService.stop(context)
        }
    }

    companion object {
        fun factory(
            settingsRepository: SettingsRepository,
            nowPlayingRepository: NowPlayingRepository,
            lyricsRepository: LyricsRepository,
            syncEngine: SyncEngine,
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return SettingsViewModel(
                    settingsRepository = settingsRepository,
                    nowPlayingRepository = nowPlayingRepository,
                    lyricsRepository = lyricsRepository,
                    syncEngine = syncEngine,
                ) as T
            }
        }
    }
}
