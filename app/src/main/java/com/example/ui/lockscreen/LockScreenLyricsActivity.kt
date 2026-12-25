package com.example.ui.lockscreen

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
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
import androidx.core.content.ContextCompat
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
import com.example.data.settings.LyricsPage
import com.example.data.settings.LyricsStyle
import com.example.data.settings.ThemeMode
import com.example.domain.sync.LyricLineNavigator
import com.example.service.LyricsForegroundService
import com.example.service.LyricsNotificationHelper
import com.example.ui.lyrics.KineticLyricsScreen
import com.example.ui.lyrics.LyricsControlActions
import com.example.ui.lyrics.LyricsScreen
import com.example.ui.theme.LockLyricsTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Full-screen time-synced lyrics displayed over the lock screen without dismissing the keyguard
 * and without turning on/waking the screen. Finishes on unlock (ACTION_USER_PRESENT) or after
 * 60 s without playback.
 */
class LockScreenLyricsActivity : ComponentActivity() {

    private var isUnlockReceiverRegistered = false
    private var launchedFromAutoStart by mutableStateOf(false)

    private val unlockReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_USER_PRESENT) {
                LyricsForegroundService.cancelLaunchNotification(this@LockScreenLyricsActivity)
                finish()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        launchedFromAutoStart = intent?.getBooleanExtra(
            LyricsNotificationHelper.EXTRA_FROM_AUTO_START,
            false,
        ) == true

        configureShowWhenLocked()
        configureEdgeToEdgeWindow()
        registerUnlockReceiver()
        // Dismiss only the transient FSI launch notification; never touch the ongoing lyric notification.
        LyricsForegroundService.cancelLaunchNotification(this)

        val container = (application as LockLyricsApp).container
        val powerManager = getSystemService(PowerManager::class.java)

        setContent {
            val syncState by container.syncEngine.syncState.collectAsStateWithLifecycle()
            val capabilities by container.controlsRepository.capabilities.collectAsStateWithLifecycle()
            val settings by container.settingsRepository.settings.collectAsStateWithLifecycle(
                initialValue = AppSettings(),
            )
            var isBatterySaverOn by remember { mutableStateOf(powerManager?.isPowerSaveMode == true) }

            LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
                isBatterySaverOn = powerManager?.isPowerSaveMode == true
                LyricsForegroundService.cancelLaunchNotification(this@LockScreenLyricsActivity)
                hideSystemBars()
            }

            // Keep screen on ONLY while actively playing, and finish after 60 s without playback.
            LaunchedEffect(syncState.nowPlaying.isPlaying) {
                if (syncState.nowPlaying.isPlaying) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    delay(IDLE_FINISH_TIMEOUT_MS)
                    if (!container.syncEngine.syncState.value.nowPlaying.isPlaying) {
                        finish()
                    }
                }
            }

            val edgeGlowActive = settings.isEdgeGlowActive(isBatterySaverOn)
            val depthDustActive = settings.isDepthDustActive(isBatterySaverOn)
            val initialPage = if (launchedFromAutoStart) LyricsPage.LYRICS else settings.defaultLyricsPage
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
                            defaultPage = initialPage,
                            onDefaultPageChange = { page ->
                                lifecycleScope.launch {
                                    container.settingsRepository.setDefaultLyricsPage(page)
                                }
                            },
                            breakMinMs = settings.breakMinMs,
                            breakDiagnosticsEnabled = settings.breakDiagnosticsEnabled,
                            constellationPageEnabled = settings.constellationPageEnabled,
                            constellationTwinkleEnabled = settings.constellationTwinkleEnabled,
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
                            defaultPage = initialPage,
                            onDefaultPageChange = { page ->
                                lifecycleScope.launch {
                                    container.settingsRepository.setDefaultLyricsPage(page)
                                }
                            },
                        )
                    }
                }
            }
        }

        hideSystemBars()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra(LyricsNotificationHelper.EXTRA_FROM_AUTO_START, false)) {
            launchedFromAutoStart = true
        }
        LyricsForegroundService.cancelLaunchNotification(this)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            hideSystemBars()
        }
    }

    override fun onDestroy() {
        unregisterUnlockReceiver()
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        super.onDestroy()
    }

    private fun registerUnlockReceiver() {
        if (isUnlockReceiverRegistered) return
        runCatching {
            ContextCompat.registerReceiver(
                this,
                unlockReceiver,
                IntentFilter(Intent.ACTION_USER_PRESENT),
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            isUnlockReceiverRegistered = true
        }
    }

    private fun unregisterUnlockReceiver() {
        if (!isUnlockReceiverRegistered) return
        runCatching {
            unregisterReceiver(unlockReceiver)
        }
        isUnlockReceiverRegistered = false
    }

    private fun openAppSettings() {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(LyricsNotificationHelper.EXTRA_OPEN_SETTINGS, true)
        }
        runCatching { startActivity(intent) }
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
        // Explicitly do NOT dismiss keyguard and do NOT turn on/wake the screen on lock.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED)
        }
    }

    companion object {
        private const val IDLE_FINISH_TIMEOUT_MS = 60_000L
    }
}
