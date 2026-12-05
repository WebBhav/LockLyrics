package com.example.data.media

import com.example.data.model.NowPlaying
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Shared in-process repository fed by NowPlayingListenerService and LyricsForegroundService.
 */
class NowPlayingRepository {
    private val _nowPlaying = MutableStateFlow(NowPlaying.Empty)
    val nowPlaying: StateFlow<NowPlaying> = _nowPlaying.asStateFlow()

    private val _isListenerConnected = MutableStateFlow(false)
    val isListenerConnected: StateFlow<Boolean> = _isListenerConnected.asStateFlow()

    private val _isForegroundServiceRunning = MutableStateFlow(false)
    val isForegroundServiceRunning: StateFlow<Boolean> = _isForegroundServiceRunning.asStateFlow()

    private val _detectedMediaPackages = MutableStateFlow<Set<String>>(emptySet())
    val detectedMediaPackages: StateFlow<Set<String>> = _detectedMediaPackages.asStateFlow()

    fun updateNowPlaying(nowPlaying: NowPlaying) {
        _nowPlaying.value = nowPlaying
    }

    fun setListenerConnected(connected: Boolean) {
        _isListenerConnected.value = connected
        if (!connected) {
            _nowPlaying.value = NowPlaying.Empty
        }
    }

    fun setForegroundServiceRunning(running: Boolean) {
        _isForegroundServiceRunning.value = running
    }

    fun recordDetectedPackages(packages: Set<String>) {
        if (packages.isNotEmpty()) {
            _detectedMediaPackages.value = _detectedMediaPackages.value + packages
        }
    }
}
