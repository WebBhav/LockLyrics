package com.example.ui.lockscreen

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.example.LockLyricsApp
import com.example.MainActivity
import com.example.data.settings.AppSettings
import com.example.data.settings.LyricsStyle
import com.example.data.settings.ThemeMode
import com.example.domain.sync.LyricLineNavigator
import com.example.service.LyricsNotificationHelper
import com.example.ui.lyrics.KineticLyricsScreen
import com.example.ui.lyrics.LyricsControlActions
import com.example.ui.lyrics.LyricsScreen
import com.example.ui.theme.LockLyricsTheme
import kotlinx.coroutines.launch

/**
 * Full-screen time-synced lyrics displayed over the lock screen without dismissing the keyguard.
 * Supports Word by word (default) and Full lines via DataStore, tap-to-reveal music controls,
 * per-song offset adjustment, rotating edge glow, and seamless portrait/landscape rotation.
 * Keeps the screen awake while music is actively playing and allows normal screen sleep when paused.
 */
class LockScreenLyricsActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        configureShowWhenLocked()
        configureEdgeToEdgeWindow()

        val container = (application as LockLyricsApp).container
        val powerManager = getSystemService(PowerManager::class.java)

        setContent {
            val syncState by container.syncEngine.syncState.collectAsStateWithLifecycle()
            val capabilities by container.controlsRepository.capabilities.collectAsStateWithLifecycle()
            val settings by container.settingsRepository.settings.collectAsStateWithLifecycle(
                initialValue = AppSettings(),
            )
            var isBatterySaverOn by remember { mutableStateOf(powerManager.isPowerSaveMode) }

            LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
                isBatterySaverOn = powerManager.isPowerSaveMode
                hideSystemBars()
            }

            // Keep screen on ONLY while actively playing
            LaunchedEffect(syncState.nowPlaying.isPlaying) {
                if (syncState.nowPlaying.isPlaying) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
            }

            val edgeGlowActive = settings.isEdgeGlowActive(isBatterySaverOn)
            val depthDustActive = settings.isDepthDustActive(isBatterySaverOn)
            val controlActions = remember(syncState, container) {
                LyricsControlActions(
                    onPlayPause = {
                        container.controlsRepository.togglePlayPause(syncState.nowPlaying.isPlaying)
                    },
                    onSkipPrevious = { container.controlsRepository.skipToPrevious() },
                    onSkipNext = { container.controlsRepository.skipToNext() },
                    onSeekBackward10s = {
                        container.controlsRepository.seekBy(
                            deltaMs = -10_000L,
                            currentPositionMs = syncState.estimatedPositionMs,
                            durationMs = syncState.nowPlaying.durationMs,
                        )
                    },
                    onSeekForward10s = {
                        container.controlsRepository.seekBy(
                            deltaMs = 10_000L,
                            currentPositionMs = syncState.estimatedPositionMs,
                            durationMs = syncState.nowPlaying.durationMs,
                        )
                    },
                    onSeekTo = { positionMs ->
                        val duration = syncState.nowPlaying.durationMs
                        val clamped = if (duration > 0L) {
                            positionMs.coerceIn(0L, duration)
                        } else {
                            positionMs.coerceAtLeast(0L)
                        }
                        container.controlsRepository.seekTo(clamped)
                    },
                    onPreviousLyricLine = {
                        val target = LyricLineNavigator.previousLineSeekTargetMs(
                            lines = syncState.lines,
                            currentIndex = syncState.currentIndex,
                            songOffsetMs = syncState.offsetMs,
                        )
                        if (target != null) {
                            container.controlsRepository.seekTo(target)
                        }
                    },
                    onNextLyricLine = {
                        val target = LyricLineNavigator.nextLineSeekTargetMs(
                            lines = syncState.lines,
                            currentIndex = syncState.currentIndex,
                            songOffsetMs = syncState.offsetMs,
                        )
                        if (target != null) {
                            container.controlsRepository.seekTo(target)
                        }
                    },
                    onAdjustOffset = { deltaMs ->
                        val key = syncState.songKey
                        if (key.isNotBlank()) {
                            lifecycleScope.launch {
                                container.songOffsetRepository.setOffsetMs(
                                    songKey = key,
                                    offsetMs = syncState.offsetMs + deltaMs,
                                )
                            }
                        }
                    },
                    onResetOffset = {
                        val key = syncState.songKey
                        if (key.isNotBlank()) {
                            lifecycleScope.launch {
                                container.songOffsetRepository.resetOffsetMs(key)
                            }
                        }
                    },
                    onRetryLyrics = { container.syncEngine.retryCurrentTrack() },
                    onClose = { finish() },
                    onOpenSettings = { openAppSettings() },
                )
            }

            LockLyricsTheme(themeMode = ThemeMode.DARK) {
                when (settings.lyricsStyle) {
                    LyricsStyle.WORD_BY_WORD -> {
                        KineticLyricsScreen(
                            syncState = syncState,
                            capabilities = capabilities,
                            controlActions = controlActions,
                            edgeGlowEnabled = edgeGlowActive,
                            cornerRadiusDp = settings.cornerRadiusDp,
                            wordsOnScreen = settings.wordsOnScreen,
                            depthDustEnabled = depthDustActive,
                            tiltParallaxEnabled = settings.tiltParallaxEnabled,
                        )
                    }

                    LyricsStyle.FULL_LINES -> {
                        LyricsScreen(
                            syncState = syncState,
                            fontSizeSp = settings.fontSizeSp,
                            capabilities = capabilities,
                            controlActions = controlActions,
                            onRetry = { container.syncEngine.retryCurrentTrack() },
                            edgeGlowEnabled = edgeGlowActive,
                            cornerRadiusDp = settings.cornerRadiusDp,
                            tapToRevealControls = true,
                        )
                    }
                }
            }
        }

        hideSystemBars()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            hideSystemBars()
        }
    }

    override fun onDestroy() {
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        super.onDestroy()
    }

    private fun openAppSettings() {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(LyricsNotificationHelper.EXTRA_OPEN_SETTINGS, true)
        }
        startActivity(intent)
        finish()
    }

    private fun configureEdgeToEdgeWindow() {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        WindowCompat.setDecorFitsSystemWindows(window, false)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isStatusBarContrastEnforced = false
            window.isNavigationBarContrastEnforced = false
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            }
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
    }

    private fun hideSystemBars() {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }

    private fun configureShowWhenLocked() {
        // Explicitly do NOT dismiss keyguard; only render above lock screen and turn screen on.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
    }
}
