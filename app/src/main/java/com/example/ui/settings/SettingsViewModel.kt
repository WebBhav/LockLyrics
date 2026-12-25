package com.example.ui.settings

import android.content.Context
import android.os.PowerManager
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.lyrics.LyricsCatalog
import com.example.data.lyrics.LyricsRepository
import com.example.data.lyrics.LyricsResult
import com.example.data.lyrics.ProviderTestOutcome
import com.example.data.lyrics.SongOffsetRepository
import com.example.data.media.NowPlayingRepository
import com.example.data.settings.AppSettings
import com.example.data.settings.LyricsPage
import com.example.data.settings.LyricsStyle
import com.example.data.settings.SettingsRepository
import com.example.data.settings.ThemeMode
import com.example.domain.lyrics.PunctuationMode
import com.example.domain.lyrics.TimingQuality
import com.example.domain.sync.SyncEngine
import com.example.service.LyricsForegroundService
import com.example.ui.lyrics.hasTiltParallaxSensor
import com.example.util.PermissionHelper
import com.example.util.PermissionSnapshot
import kotlinx.coroutines.Job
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
    val isBatterySaverOn: Boolean = false,
    val activeSongKey: String = "",
    val activeSongLabel: String = "",
    val activeSongOffsetMs: Int = 0,
    val configuredProviders: List<String> = emptyList(),
    val activeSourceName: String = "",
    val activeTimingQuality: TimingQuality = TimingQuality.NONE,
    val activeWordTimingReal: Boolean = false,
    val activeFromCache: Boolean = false,
    val isTestingProviders: Boolean = false,
    val providerTestResults: List<ProviderTestOutcome> = emptyList(),
    val providerTestTrackLabel: String = "",
    val hasTiltSensor: Boolean = true,
) {
    val isEdgeGlowActive: Boolean
        get() = settings.isEdgeGlowActive(isBatterySaverOn)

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
    private val songOffsetRepository: SongOffsetRepository,
    private val syncEngine: SyncEngine,
) : ViewModel() {

    private val _permissions = MutableStateFlow(PermissionSnapshot())
    private val _installedApps = MutableStateFlow<List<AppEntry>>(emptyList())
    private val _isLoadingApps = MutableStateFlow(true)
    private val _searchQuery = MutableStateFlow("")
    private val _showAllApps = MutableStateFlow(false)
    private val _isBatterySaverOn = MutableStateFlow(false)
    private val _hasTiltSensor = MutableStateFlow(true)
    private val _isTestingProviders = MutableStateFlow(false)
    private val _providerTestResults = MutableStateFlow<List<ProviderTestOutcome>>(emptyList())
    private val _providerTestTrackLabel = MutableStateFlow("")
    private var providerTestJob: Job? = null

    private val filterInputs = combine(
        _installedApps,
        _isLoadingApps,
        _searchQuery,
        _showAllApps,
    ) { apps, loading, query, showAll ->
        FilterBundle(apps, loading, query, showAll)
    }

    private val systemInputs = combine(
        _permissions,
        _isBatterySaverOn,
        lyricsRepository.cachedCount,
        _hasTiltSensor,
    ) { permissions, batterySaver, cachedCount, hasTilt ->
        SystemBundle(permissions, batterySaver, cachedCount, hasTilt)
    }

    private val providerTestInputs = combine(
        _isTestingProviders,
        _providerTestResults,
        _providerTestTrackLabel,
    ) { isTesting, results, label ->
        ProviderTestBundle(isTesting, results, label)
    }

    private data class FilterBundle(
        val apps: List<AppEntry>,
        val isLoading: Boolean,
        val searchQuery: String,
        val showAll: Boolean,
    )

    private data class SystemBundle(
        val permissions: PermissionSnapshot,
        val isBatterySaverOn: Boolean,
        val cachedCount: Int,
        val hasTiltSensor: Boolean,
    )

    private data class ProviderTestBundle(
        val isTesting: Boolean,
        val results: List<ProviderTestOutcome>,
        val trackLabel: String,
    )

    val uiState: StateFlow<SettingsUiState> = combine(
        settingsRepository.settings,
        systemInputs,
        filterInputs,
        syncEngine.syncState,
        providerTestInputs,
    ) { settings, sys, filters, syncState, providerTest ->
        val track = syncState.nowPlaying
        val trackLabel = listOf(track.title, track.artist)
            .filter { it.isNotBlank() }
            .joinToString(" · ")
        SettingsUiState(
            settings = settings,
            permissions = sys.permissions,
            installedApps = filters.apps,
            isLoadingApps = filters.isLoading,
            searchQuery = filters.searchQuery,
            showAllInstalledApps = filters.showAll,
            cachedLyricsCount = sys.cachedCount,
            isBatterySaverOn = sys.isBatterySaverOn,
            activeSongKey = syncState.songKey,
            activeSongLabel = trackLabel,
            activeSongOffsetMs = syncState.offsetMs,
            configuredProviders = lyricsRepository.configuredProviderNames,
            activeSourceName = when (val res = syncState.lyricsResult) {
                is LyricsResult.Synced -> res.sourceName
                is LyricsResult.Plain -> res.sourceName
                is LyricsResult.NotFound -> res.sourceName
                else -> ""
            },
            activeTimingQuality = when (val res = syncState.lyricsResult) {
                is LyricsResult.Synced -> res.timingQuality
                is LyricsResult.Plain -> TimingQuality.PLAIN
                else -> TimingQuality.NONE
            },
            activeWordTimingReal = (syncState.lyricsResult as? LyricsResult.Synced)?.isWordTimingReal == true,
            activeFromCache = when (val res = syncState.lyricsResult) {
                is LyricsResult.Synced -> res.fromCache
                is LyricsResult.Plain -> res.fromCache
                is LyricsResult.NotFound -> res.fromCache
                else -> false
            },
            isTestingProviders = providerTest.isTesting,
            providerTestResults = providerTest.results,
            providerTestTrackLabel = providerTest.trackLabel,
            hasTiltSensor = sys.hasTiltSensor,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = SettingsUiState(
            configuredProviders = lyricsRepository.configuredProviderNames,
        ),
    )

    fun refreshPermissionsAndApps(context: Context) {
        _permissions.value = PermissionHelper.checkAll(context)
        val powerManager = context.getSystemService(PowerManager::class.java)
        _isBatterySaverOn.value = powerManager?.isPowerSaveMode == true
        _hasTiltSensor.value = hasTiltParallaxSensor(context)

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

    fun setCurrentSongOffsetMs(offsetMs: Int) {
        val songKey = uiState.value.activeSongKey
        if (songKey.isBlank()) return
        viewModelScope.launch {
            songOffsetRepository.setOffsetMs(songKey, offsetMs)
        }
    }

    fun resetCurrentSongOffsetMs() {
        val songKey = uiState.value.activeSongKey
        if (songKey.isBlank()) return
        viewModelScope.launch {
            songOffsetRepository.resetOffsetMs(songKey)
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

    fun setLyricsStyle(lyricsStyle: LyricsStyle) {
        viewModelScope.launch {
            settingsRepository.setLyricsStyle(lyricsStyle)
        }
    }

    fun setPunctuationMode(mode: PunctuationMode) {
        viewModelScope.launch {
            settingsRepository.setPunctuationMode(mode)
        }
    }

    fun setEdgeGlowEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setEdgeGlowEnabled(enabled)
        }
    }

    fun setCornerRadiusDp(radiusDp: Float) {
        viewModelScope.launch {
            settingsRepository.setCornerRadiusDp(radiusDp)
        }
    }

    fun setFallbackLyricsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setFallbackLyricsEnabled(enabled)
        }
    }

    fun toggleProviderEnabled(providerId: String) {
        viewModelScope.launch {
            val current = uiState.value.settings.enabledProviders
            val updated = if (providerId in current) current - providerId else current + providerId
            settingsRepository.setEnabledProviders(updated)
        }
    }

    fun moveProviderUp(providerId: String) {
        viewModelScope.launch {
            val order = LyricsCatalog.normalizeOrder(uiState.value.settings.providerOrder).toMutableList()
            val idx = order.indexOf(providerId)
            if (idx > 0) {
                val item = order.removeAt(idx)
                order.add(idx - 1, item)
                settingsRepository.setProviderOrder(order)
            }
        }
    }

    fun moveProviderDown(providerId: String) {
        viewModelScope.launch {
            val order = LyricsCatalog.normalizeOrder(uiState.value.settings.providerOrder).toMutableList()
            val idx = order.indexOf(providerId)
            if (idx in 0 until order.lastIndex) {
                val item = order.removeAt(idx)
                order.add(idx + 1, item)
                settingsRepository.setProviderOrder(order)
            }
        }
    }

    fun setDefaultLyricsPage(page: LyricsPage) {
        viewModelScope.launch {
            settingsRepository.setDefaultLyricsPage(page)
        }
    }

    fun setWordsOnScreen(count: Int) {
        viewModelScope.launch {
            settingsRepository.setWordsOnScreen(count)
        }
    }

    fun setDepthDustEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setDepthDustEnabled(enabled)
        }
    }

    fun setTiltParallaxEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setTiltParallaxEnabled(enabled)
        }
    }

    fun setBreakMinSeconds(seconds: Int) {
        viewModelScope.launch {
            settingsRepository.setBreakMinSeconds(seconds)
        }
    }

    fun setBreakDiagnosticsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setBreakDiagnosticsEnabled(enabled)
        }
    }

    fun setConstellationPageEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setConstellationPageEnabled(enabled)
        }
    }

    fun setConstellationTwinkleEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setConstellationTwinkleEnabled(enabled)
        }
    }

    fun testProvidersWithCurrentSong() {
        val track = syncEngine.syncState.value.nowPlaying
        if (!track.hasTrack) return
        providerTestJob?.cancel()
        providerTestJob = viewModelScope.launch {
            _isTestingProviders.value = true
            _providerTestResults.value = emptyList()
            _providerTestTrackLabel.value = listOf(track.title, track.artist)
                .filter { it.isNotBlank() }
                .joinToString(" · ")
            try {
                val outcomes = lyricsRepository.testProviders(
                    title = track.title,
                    artist = track.artist,
                    album = track.album,
                    durationMs = track.durationMs,
                    isrc = track.isrc,
                    providerOrder = uiState.value.settings.providerOrder,
                )
                _providerTestResults.value = outcomes
            } finally {
                _isTestingProviders.value = false
            }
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
            songOffsetRepository: SongOffsetRepository,
            syncEngine: SyncEngine,
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return SettingsViewModel(
                    settingsRepository = settingsRepository,
                    nowPlayingRepository = nowPlayingRepository,
                    lyricsRepository = lyricsRepository,
                    songOffsetRepository = songOffsetRepository,
                    syncEngine = syncEngine,
                ) as T
            }
        }
    }
}
