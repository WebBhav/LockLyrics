package com.example.service

import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.LockLyricsApp
import com.example.R
import com.example.data.media.ControlsRepository
import com.example.data.media.NowPlayingRepository
import com.example.data.settings.AppSettings
import com.example.data.settings.SettingsRepository
import com.example.domain.sync.SyncEngine
import com.example.domain.sync.SyncState
import com.example.util.PermissionHelper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

class LyricsForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private lateinit var syncEngine: SyncEngine
    private lateinit var settingsRepository: SettingsRepository
    private lateinit var nowPlayingRepository: NowPlayingRepository
    private lateinit var controlsRepository: ControlsRepository
    private lateinit var notificationManager: NotificationManager
    private lateinit var keyguardManager: KeyguardManager

    private var collectorJob: Job? = null
    private var pauseGraceStopJob: Job? = null
    private var lastPublishedContent: LyricNotificationContent? = null
    private var lastMinimalSubText: String? = null
    private var latestSettings: AppSettings = AppSettings()
    private var hasTriggeredFullScreenForCurrentLock = false
    private var screenReceiverRegistered = false

    private val screenStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            try {
                when (intent?.action) {
                    Intent.ACTION_SCREEN_OFF -> {
                        hasTriggeredFullScreenForCurrentLock = false
                        maybePostFullScreenLockNotification(
                            syncState = syncEngine.syncState.value,
                            settings = latestSettings,
                            forceLockedAssumption = true,
                        )
                    }
                    Intent.ACTION_USER_PRESENT -> {
                        hasTriggeredFullScreenForCurrentLock = false
                        notificationManager.cancel(LyricsNotificationHelper.NOTIFICATION_ID_FULLSCREEN)
                    }
                }
            } catch (t: Throwable) {
                Log.e(TAG, "Error handling screen state broadcast", t)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        try {
            val container = (application as LockLyricsApp).container
            syncEngine = container.syncEngine
            settingsRepository = container.settingsRepository
            nowPlayingRepository = container.nowPlayingRepository
            controlsRepository = container.controlsRepository
            notificationManager = getSystemService(NotificationManager::class.java)
            keyguardManager = getSystemService(KeyguardManager::class.java)
            LyricsNotificationHelper.ensureChannels(this)
            registerScreenStateReceiver()
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to initialize LyricsForegroundService", t)
            stopSelf()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        return try {
            if (!::syncEngine.isInitialized || !::notificationManager.isInitialized) {
                stopSelf()
                return START_NOT_STICKY
            }

            when (intent?.action) {
                LyricsNotificationHelper.ACTION_STOP_SERVICE -> {
                    stopServiceGracefully()
                    return START_NOT_STICKY
                }
                LyricsNotificationHelper.ACTION_MEDIA_PREVIOUS -> {
                    controlsRepository.skipToPrevious()
                    return START_NOT_STICKY
                }
                LyricsNotificationHelper.ACTION_MEDIA_PLAY_PAUSE -> {
                    val isPlaying = syncEngine.syncState.value.nowPlaying.isPlaying
                    controlsRepository.togglePlayPause(isPlaying)
                    return START_NOT_STICKY
                }
                LyricsNotificationHelper.ACTION_MEDIA_NEXT -> {
                    controlsRepository.skipToNext()
                    return START_NOT_STICKY
                }
            }

            val initialState = syncEngine.syncState.value
            val initialContent = formatContent(initialState)
            val initialNotification = LyricsNotificationHelper.buildLiveLyricsNotification(
                context = this,
                content = initialContent,
                albumArt = initialState.nowPlaying.albumArt,
                openLockScreenActivityOnTap = latestSettings.lockScreenActivityEnabled,
            )

            // Matches android:foregroundServiceType="mediaPlayback" in AndroidManifest.xml
            val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            } else {
                0
            }

            try {
                ServiceCompat.startForeground(
                    this,
                    LyricsNotificationHelper.NOTIFICATION_ID_LIVE,
                    initialNotification,
                    fgsType,
                )
                lastPublishedContent = initialContent
                nowPlayingRepository.setForegroundServiceRunning(true)
            } catch (t: Throwable) {
                Log.e(TAG, "Failed to enter foreground state", t)
                nowPlayingRepository.setForegroundServiceRunning(false)
                stopSelf()
                return START_NOT_STICKY
            }

            startCollectingSyncState()
            START_NOT_STICKY
        } catch (t: Throwable) {
            Log.e(TAG, "Unexpected error in onStartCommand", t)
            runCatching { stopSelf() }
            START_NOT_STICKY
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        try {
            unregisterScreenStateReceiver()
            pauseGraceStopJob?.cancel()
            collectorJob?.cancel()
            if (::notificationManager.isInitialized) {
                notificationManager.cancel(LyricsNotificationHelper.NOTIFICATION_ID_FULLSCREEN)
            }
            if (::nowPlayingRepository.isInitialized) {
                nowPlayingRepository.setForegroundServiceRunning(false)
            }
            serviceScope.cancel()
        } catch (t: Throwable) {
            Log.e(TAG, "Error in LyricsForegroundService.onDestroy", t)
        } finally {
            super.onDestroy()
        }
    }

    private fun startCollectingSyncState() {
        if (collectorJob?.isActive == true) return

        collectorJob = serviceScope.launch {
            try {
                combine(
                    syncEngine.syncState,
                    settingsRepository.settings,
                ) { syncState, settings ->
                    syncState to settings
                }.collect { (syncState, settings) ->
                    latestSettings = settings

                    if (!settings.ongoingNotificationEnabled && !settings.lockScreenActivityEnabled) {
                        stopServiceGracefully()
                        return@collect
                    }

                    val track = syncState.nowPlaying
                    if (!track.hasTrack) {
                        stopServiceGracefully()
                        return@collect
                    }

                    if (track.isPlaying) {
                        pauseGraceStopJob?.cancel()
                        pauseGraceStopJob = null
                        maybePostFullScreenLockNotification(
                            syncState = syncState,
                            settings = settings,
                            forceLockedAssumption = false,
                        )
                    } else if (pauseGraceStopJob == null) {
                        pauseGraceStopJob = serviceScope.launch {
                            delay(PAUSE_GRACE_PERIOD_MS)
                            if (!syncEngine.syncState.value.nowPlaying.isPlaying) {
                                stopServiceGracefully()
                            }
                        }
                    }

                    if (!PermissionHelper.areNotificationsEnabled(this@LyricsForegroundService)) {
                        return@collect
                    }

                    if (settings.ongoingNotificationEnabled) {
                        lastMinimalSubText = null
                        val nextContent = formatContent(syncState)
                        // Update ONLY when lyric line, song, or playback state changes
                        if (nextContent != lastPublishedContent) {
                            lastPublishedContent = nextContent
                            val updatedNotification = LyricsNotificationHelper.buildLiveLyricsNotification(
                                context = this@LyricsForegroundService,
                                content = nextContent,
                                albumArt = track.albumArt,
                                openLockScreenActivityOnTap = settings.lockScreenActivityEnabled,
                            )
                            safeNotify(
                                LyricsNotificationHelper.NOTIFICATION_ID_LIVE,
                                updatedNotification,
                            )
                        }
                    } else {
                        lastPublishedContent = null
                        val minimalSubText = listOf(track.title, track.artist)
                            .filter { it.isNotBlank() }
                            .joinToString(" · ")
                        if (minimalSubText != lastMinimalSubText) {
                            lastMinimalSubText = minimalSubText
                            val minimalNotification = LyricsNotificationHelper.buildMinimalStandbyNotification(
                                context = this@LyricsForegroundService,
                                songSubText = minimalSubText,
                            )
                            safeNotify(
                                LyricsNotificationHelper.NOTIFICATION_ID_LIVE,
                                minimalNotification,
                            )
                        }
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                Log.e(TAG, "Error collecting sync state in LyricsForegroundService", t)
            }
        }
    }

    private fun maybePostFullScreenLockNotification(
        syncState: SyncState,
        settings: AppSettings,
        forceLockedAssumption: Boolean,
    ) {
        if (!settings.lockScreenActivityEnabled) return
        if (!syncState.nowPlaying.isPlaying || !syncState.nowPlaying.hasTrack) return
        if (!PermissionHelper.areNotificationsEnabled(this)) return

        val isLocked = forceLockedAssumption || keyguardManager.isKeyguardLocked
        if (!isLocked || hasTriggeredFullScreenForCurrentLock) return

        hasTriggeredFullScreenForCurrentLock = true
        val allowFsi = PermissionHelper.isFullScreenIntentAllowed(this)
        val notification = LyricsNotificationHelper.buildFullScreenLaunchNotification(
            context = this,
            trackTitle = syncState.nowPlaying.title,
            trackArtist = syncState.nowPlaying.artist,
            albumArt = syncState.nowPlaying.albumArt,
            allowFullScreenIntent = allowFsi,
        )
        safeNotify(LyricsNotificationHelper.NOTIFICATION_ID_FULLSCREEN, notification)
    }

    private fun safeNotify(notificationId: Int, notification: Notification) {
        if (!PermissionHelper.areNotificationsEnabled(this)) return
        try {
            notificationManager.notify(notificationId, notification)
        } catch (t: Throwable) {
            Log.w(TAG, "Unable to post notification id=$notificationId", t)
        }
    }

    private fun registerScreenStateReceiver() {
        if (screenReceiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        ContextCompat.registerReceiver(
            this,
            screenStateReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        screenReceiverRegistered = true
    }

    private fun unregisterScreenStateReceiver() {
        if (!screenReceiverRegistered) return
        runCatching { unregisterReceiver(screenStateReceiver) }
        screenReceiverRegistered = false
    }

    private fun formatContent(syncState: SyncState): LyricNotificationContent {
        return LyricsNotificationFormatter.format(
            syncState = syncState,
            loadingLabel = getString(R.string.lyrics_status_loading),
            noLyricsLabel = getString(R.string.lyrics_status_not_found),
            instrumentalLabel = getString(R.string.lyrics_status_instrumental),
        )
    }

    private fun stopServiceGracefully() {
        try {
            pauseGraceStopJob?.cancel()
            collectorJob?.cancel()
            if (::notificationManager.isInitialized) {
                notificationManager.cancel(LyricsNotificationHelper.NOTIFICATION_ID_FULLSCREEN)
            }
            if (::nowPlayingRepository.isInitialized) {
                nowPlayingRepository.setForegroundServiceRunning(false)
            }
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
        } catch (t: Throwable) {
            Log.w(TAG, "Error stopping LyricsForegroundService gracefully", t)
        }
    }

    companion object {
        private const val TAG = "LyricsForegroundService"
        private const val PAUSE_GRACE_PERIOD_MS = 15_000L

        fun start(context: Context) {
            if (!PermissionHelper.areNotificationsEnabled(context)) {
                Log.w(TAG, "Skipping foreground service start: notifications not enabled or POST_NOTIFICATIONS denied")
                return
            }
            val intent = Intent(context, LyricsForegroundService::class.java)
            try {
                ContextCompat.startForegroundService(context, intent)
            } catch (t: Throwable) {
                Log.w(TAG, "Unable to start LyricsForegroundService: ${t.message}", t)
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, LyricsForegroundService::class.java)
            try {
                context.stopService(intent)
            } catch (t: Throwable) {
                Log.w(TAG, "Unable to stop LyricsForegroundService: ${t.message}", t)
            }
        }
    }
}
