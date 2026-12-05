package com.example.service

import android.app.KeyguardManager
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
import com.example.data.media.NowPlayingRepository
import com.example.data.settings.AppSettings
import com.example.data.settings.SettingsRepository
import com.example.domain.sync.SyncEngine
import com.example.domain.sync.SyncState
import com.example.util.PermissionHelper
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
        }
    }

    override fun onCreate() {
        super.onCreate()
        val container = (application as LockLyricsApp).container
        syncEngine = container.syncEngine
        settingsRepository = container.settingsRepository
        nowPlayingRepository = container.nowPlayingRepository
        notificationManager = getSystemService(NotificationManager::class.java)
        keyguardManager = getSystemService(KeyguardManager::class.java)
        LyricsNotificationHelper.ensureChannels(this)
        registerScreenStateReceiver()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == LyricsNotificationHelper.ACTION_STOP_SERVICE) {
            stopServiceGracefully()
            return START_NOT_STICKY
        }

        val initialState = syncEngine.syncState.value
        val initialContent = formatContent(initialState)
        val initialNotification = LyricsNotificationHelper.buildLiveLyricsNotification(
            context = this,
            content = initialContent,
            albumArt = initialState.nowPlaying.albumArt,
            openLockScreenActivityOnTap = latestSettings.lockScreenActivityEnabled,
        )

        val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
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
        } catch (e: Exception) {
            Log.e(TAG, "Failed to enter foreground state", e)
            nowPlayingRepository.setForegroundServiceRunning(false)
            stopSelf()
            return START_NOT_STICKY
        }

        startCollectingSyncState()
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        unregisterScreenStateReceiver()
        pauseGraceStopJob?.cancel()
        collectorJob?.cancel()
        notificationManager.cancel(LyricsNotificationHelper.NOTIFICATION_ID_FULLSCREEN)
        nowPlayingRepository.setForegroundServiceRunning(false)
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun startCollectingSyncState() {
        if (collectorJob?.isActive == true) return

        collectorJob = serviceScope.launch {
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

                if (!PermissionHelper.isPostNotificationsGranted(this@LyricsForegroundService)) {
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
                        notificationManager.notify(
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
                        notificationManager.notify(
                            LyricsNotificationHelper.NOTIFICATION_ID_LIVE,
                            minimalNotification,
                        )
                    }
                }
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
        if (!PermissionHelper.isPostNotificationsGranted(this)) return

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
        notificationManager.notify(LyricsNotificationHelper.NOTIFICATION_ID_FULLSCREEN, notification)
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
        pauseGraceStopJob?.cancel()
        collectorJob?.cancel()
        notificationManager.cancel(LyricsNotificationHelper.NOTIFICATION_ID_FULLSCREEN)
        nowPlayingRepository.setForegroundServiceRunning(false)
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    companion object {
        private const val TAG = "LyricsForegroundService"
        private const val PAUSE_GRACE_PERIOD_MS = 15_000L

        fun start(context: Context) {
            if (!PermissionHelper.isPostNotificationsGranted(context)) {
                Log.w(TAG, "Skipping foreground service start: POST_NOTIFICATIONS not granted")
                return
            }
            val intent = Intent(context, LyricsForegroundService::class.java)
            runCatching {
                ContextCompat.startForegroundService(context, intent)
            }.onFailure { e ->
                Log.w(TAG, "Unable to start LyricsForegroundService: ${e.message}")
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, LyricsForegroundService::class.java)
            runCatching { context.stopService(intent) }
        }
    }
}
