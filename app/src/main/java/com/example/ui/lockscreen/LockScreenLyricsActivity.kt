package com.example.ui.lockscreen

import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.example.LockLyricsApp
import com.example.data.settings.AppSettings
import com.example.ui.lyrics.LyricsScreen
import com.example.ui.theme.LockLyricsTheme
import kotlinx.coroutines.launch

/**
 * Full-screen time-synced lyrics displayed over the lock screen without dismissing the keyguard.
 * Keeps the screen awake while music is actively playing and allows normal screen sleep when paused.
 */
class LockScreenLyricsActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        configureShowWhenLocked()

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )

        val container = (application as LockLyricsApp).container

        setContent {
            val syncState by container.syncEngine.syncState.collectAsStateWithLifecycle()
            val settings by container.settingsRepository.settings.collectAsStateWithLifecycle(
                initialValue = AppSettings(),
            )

            // Keep screen on ONLY while actively playing
            LaunchedEffect(syncState.nowPlaying.isPlaying) {
                if (syncState.nowPlaying.isPlaying) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
            }

            LockLyricsTheme(themeMode = settings.themeMode) {
                LyricsScreen(
                    syncState = syncState,
                    fontSizeSp = settings.fontSizeSp,
                    onOffsetChange = { newOffset ->
                        lifecycleScope.launch {
                            container.settingsRepository.setOffsetMs(newOffset)
                        }
                    },
                    onRetry = { container.syncEngine.refetchCurrentTrack() },
                    onClose = { finish() },
                )
            }
        }
    }

    override fun onDestroy() {
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        super.onDestroy()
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
