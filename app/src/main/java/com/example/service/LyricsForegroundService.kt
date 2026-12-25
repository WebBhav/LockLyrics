package com.example.service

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
import com.example.ui.lockscreen.LockScreenLyricsActivity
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

    private var collectorJob: Job? = null
    private var pauseGraceStopJob: Job? = null
    private var lastPublishedContent: LyricNotificationContent? = null
    private var lastMinimalSubText: String? = null
    private var latestSettings: AppSettings = AppSettings()
    private var isScreenReceiverRegistered = false

    private val screenStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent?) {
            try {
                when (intent?.action) {
                    Intent.ACTION_SCREEN_OFF -> {
                        if (!::syncEngine.isInitialized) return
                        attemptLockScreenAutoStart(
                            context = this@LyricsForegroundService,
                            trigger = "screen_off",
                            syncEngine = syncEngine,
                            settings = latestSettings,
                        )
                    }

                    Intent.ACTION_USER_PRESENT -> {
                        cancelLaunchNotification(this@LyricsForegroundService)
                    }
                }
            } catch (t: Throwable) {
                Log.w(TAG, "Error handling screen state broadcast", t)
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
            LyricsNotificationHelper.ensureChannels(this)
            ensureScreenReceiverRegistered()
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to initialize LyricsForegroundService", t)
            LockScreenDiagnostics.recordNotificationStatus("Blocked (service init error: ${t.javaClass.simpleName})")
            stopSelf()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        return try {
            if (!::syncEngine.isInitialized || !::notificationManager.isInitialized) {
                stopSelf()
                return START_NOT_STICKY
            }

            ensureScreenReceiverRegistered()

            when (intent?.action) {
                LyricsNotificationHelper.ACTION_STOP_SERVICE -> {
                    stopServiceGracefully("Blocked (stopped by user)")
                    return START_NOT_STICKY
                }
                LyricsNotificationHelper.ACTION_MEDIA_PREVIOUS -> {
                    controlsRepository.skipToPrevious()
                    return START_STICKY
                }
                LyricsNotificationHelper.ACTION_MEDIA_PLAY_PAUSE -> {
                    val isPlaying = syncEngine.syncState.value.nowPlaying.isPlaying
                    controlsRepository.togglePlayPause(isPlaying)
                    return START_STICKY
                }
                LyricsNotificationHelper.ACTION_MEDIA_NEXT -> {
                    controlsRepository.skipToNext()
                    return START_STICKY
                }
            }

            val initialState = syncEngine.syncState.value
            val initialContent = formatContent(initialState)
            val initialNotification = if (latestSettings.ongoingNotificationEnabled) {
                LyricsNotificationHelper.buildLiveLyricsNotification(
                    context = this,
                    content = initialContent,
                    albumArt = initialState.nowPlaying.albumArt,
                    openLockScreenActivityOnTap = latestSettings.lockScreenActivityEnabled,
                )
            } else {
                val subText = listOf(initialState.nowPlaying.title, initialState.nowPlaying.artist)
                    .filter { it.isNotBlank() }
                    .joinToString(" · ")
                LyricsNotificationHelper.buildMinimalStandbyNotification(
                    context = this,
                    songSubText = subText,
                )
            }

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
                lastPublishedContent = if (latestSettings.ongoingNotificationEnabled) initialContent else null
                nowPlayingRepository.setForegroundServiceRunning(true)
                val blockReason = LockScreenDiagnostics.diagnoseNotificationBlockReason(
                    context = this,
                    settings = latestSettings,
                    nowPlaying = initialState.nowPlaying,
                )
                LockScreenDiagnostics.recordNotificationStatus(blockReason ?: "Posted")
            } catch (t: Throwable) {
                Log.e(TAG, "Failed to enter foreground state", t)
                nowPlayingRepository.setForegroundServiceRunning(false)
                LockScreenDiagnostics.recordNotificationStatus("Blocked (startForeground failed: ${t.javaClass.simpleName})")
                stopSelf()
                return START_NOT_STICKY
            }

            startCollectingSyncState()
            START_STICKY
        } catch (t: Throwable) {
            Log.e(TAG, "Unexpected error in onStartCommand", t)
            LockScreenDiagnostics.recordNotificationStatus("Blocked (error: ${t.javaClass.simpleName})")
            runCatching { stopSelf() }
            START_NOT_STICKY
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        try {
            unregisterScreenReceiver()
            pauseGraceStopJob?.cancel()
            collectorJob?.cancel()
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

    private fun ensureScreenReceiverRegistered() {
        if (isScreenReceiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        runCatching {
            ContextCompat.registerReceiver(
                this,
                screenStateReceiver,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            isScreenReceiverRegistered = true
        }.onFailure { t ->
            Log.w(TAG, "Failed to register screen state receiver", t)
        }
    }

    private fun unregisterScreenReceiver() {
        if (!isScreenReceiverRegistered) return
        runCatching {
            unregisterReceiver(screenStateReceiver)
        }
        isScreenReceiverRegistered = false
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
                        stopServiceGracefully("Blocked (both notification and auto-start are off)")
                        return@collect
                    }

                    val track = syncState.nowPlaying
                    if (!track.hasTrack) {
                        stopServiceGracefully("Blocked (no active track)")
                        return@collect
                    }

                    if (track.isPlaying) {
                        pauseGraceStopJob?.cancel()
                        pauseGraceStopJob = null
                    } else if (pauseGraceStopJob == null) {
                        pauseGraceStopJob = serviceScope.launch {
                            delay(PAUSE_GRACE_PERIOD_MS)
                            if (!syncEngine.syncState.value.nowPlaying.isPlaying) {
                                stopServiceGracefully("Blocked (paused over 65 s)")
                            }
                        }
                    }

                    val blockReason = LockScreenDiagnostics.diagnoseNotificationBlockReason(
                        context = this@LyricsForegroundService,
                        settings = settings,
                        nowPlaying = track,
                    )

                    if (!PermissionHelper.areNotificationsEnabled(this@LyricsForegroundService)) {
                        LockScreenDiagnostics.recordNotificationStatus(
                            blockReason ?: "Blocked (App notifications disabled)"
                        )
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
                            val posted = safeNotify(
                                LyricsNotificationHelper.NOTIFICATION_ID_LIVE,
                                updatedNotification,
                            )
                            if (posted) {
                                LockScreenDiagnostics.recordNotificationStatus(blockReason ?: "Posted")
                            }
                        } else if (blockReason != null) {
                            LockScreenDiagnostics.recordNotificationStatus(blockReason)
                        } else {
                            LockScreenDiagnostics.recordNotificationStatus("Posted")
                        }
                    } else {
                        lastPublishedContent = null
                        LockScreenDiagnostics.recordNotificationStatus("Blocked (Lyric notification setting is off)")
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
                LockScreenDiagnostics.recordNotificationStatus("Blocked (collector error: ${t.javaClass.simpleName})")
            }
        }
    }

    private fun safeNotify(notificationId: Int, notification: Notification): Boolean {
        if (!PermissionHelper.areNotificationsEnabled(this)) {
            LockScreenDiagnostics.recordNotificationStatus("Blocked (App notifications disabled)")
            return false
        }
        return try {
            notificationManager.notify(notificationId, notification)
            true
        } catch (t: Throwable) {
            Log.w(TAG, "Unable to post notification id=$notificationId", t)
            LockScreenDiagnostics.recordNotificationStatus("Blocked (notify error: ${t.javaClass.simpleName})")
            false
        }
    }

    private fun formatContent(syncState: SyncState): LyricNotificationContent {
        return LyricsNotificationFormatter.format(
            syncState = syncState,
            loadingLabel = getString(R.string.lyrics_status_loading),
            noLyricsLabel = getString(R.string.lyrics_status_not_found),
            instrumentalLabel = getString(R.string.lyrics_status_instrumental),
        )
    }

    private fun stopServiceGracefully(reasonStatus: String) {
        try {
            pauseGraceStopJob?.cancel()
            collectorJob?.cancel()
            unregisterScreenReceiver()
            if (::nowPlayingRepository.isInitialized) {
                nowPlayingRepository.setForegroundServiceRunning(false)
            }
            LockScreenDiagnostics.recordNotificationStatus(reasonStatus)
            cancelLaunchNotification(this)
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
        } catch (t: Throwable) {
            Log.w(TAG, "Error stopping LyricsForegroundService gracefully", t)
        }
    }

    companion object {
        private const val TAG = "LyricsForegroundService"
        private const val PAUSE_GRACE_PERIOD_MS = 65_000L

        fun start(context: Context) {
            if (!PermissionHelper.areNotificationsEnabled(context)) {
                val reason = if (!PermissionHelper.isPostNotificationsGranted(context)) {
                    "Blocked (POST_NOTIFICATIONS denied)"
                } else {
                    "Blocked (App notifications disabled)"
                }
                LockScreenDiagnostics.recordNotificationStatus(reason)
                Log.w(TAG, "Skipping foreground service start: $reason")
                return
            }
            val intent = Intent(context, LyricsForegroundService::class.java)
            try {
                ContextCompat.startForegroundService(context, intent)
            } catch (t: Throwable) {
                LockScreenDiagnostics.recordNotificationStatus("Blocked (start error: ${t.javaClass.simpleName})")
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

        fun cancelLaunchNotification(context: Context) {
            runCatching {
                context.getSystemService(NotificationManager::class.java)
                    ?.cancel(LyricsNotificationHelper.NOTIFICATION_ID_LAUNCH)
            }
        }

        /**
         * Shared auto-start code path used by both ACTION_SCREEN_OFF and the Setup card's
         * "Test lock-screen start" button (after its 5 s countdown).
         * Never removes the ongoing lyric notification (NOTIFICATION_ID_LIVE).
         */
        fun attemptLockScreenAutoStart(
            context: Context,
            trigger: String,
            syncEngine: SyncEngine?,
            settings: AppSettings,
        ) {
            val state = syncEngine?.syncState?.value
            val track = state?.nowPlaying

            if (!settings.lockScreenActivityEnabled) {
                LockScreenDiagnostics.recordAutoStart(
                    method = "none",
                    result = "skipped",
                    reason = "$trigger (auto-start setting off)",
                )
                return
            }

            if (track == null || !track.hasTrack || !track.isPlaying) {
                val why = if (track == null || !track.hasTrack) "no active track" else "playback paused"
                LockScreenDiagnostics.recordAutoStart(
                    method = "none",
                    result = "skipped",
                    reason = "$trigger ($why)",
                )
                return
            }

            if (!settings.isPackageAllowed(track.packageName)) {
                LockScreenDiagnostics.recordAutoStart(
                    method = "none",
                    result = "skipped",
                    reason = "$trigger (app not in allowlist)",
                )
                return
            }

            val activityIntent = Intent(context, LockScreenLyricsActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(LyricsNotificationHelper.EXTRA_FROM_AUTO_START, true)
            }

            val canTryDirectLaunch = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q ||
                PermissionHelper.canDrawOverlays(context)

            // 1. Try direct startActivity first when allowed.
            if (canTryDirectLaunch) {
                val directError = try {
                    context.startActivity(activityIntent)
                    null
                } catch (t: Throwable) {
                    t.javaClass.simpleName
                }
                if (directError == null) {
                    LockScreenDiagnostics.recordAutoStart(
                        method = "direct startActivity",
                        result = "sent",
                        reason = trigger,
                    )
                    return
                }
                // Direct launch threw; fall through to full-screen-intent fallback.
                postFullScreenFallback(
                    context = context,
                    songSubText = listOf(track.title, track.artist).filter { it.isNotBlank() }.joinToString(" · "),
                    reason = "$trigger (direct failed: $directError)",
                )
                return
            }

            // 2. Fallback: post full-screen-intent notification on separate IMPORTANCE_HIGH channel.
            postFullScreenFallback(
                context = context,
                songSubText = listOf(track.title, track.artist).filter { it.isNotBlank() }.joinToString(" · "),
                reason = "$trigger (no overlay permission for direct launch)",
            )
        }

        private fun postFullScreenFallback(
            context: Context,
            songSubText: String,
            reason: String,
        ) {
            if (!PermissionHelper.areNotificationsEnabled(context)) {
                LockScreenDiagnostics.recordAutoStart(
                    method = "full-screen intent",
                    result = "blocked",
                    reason = "$reason (notifications disabled)",
                )
                return
            }
            if (!PermissionHelper.isFullScreenIntentAllowed(context)) {
                LockScreenDiagnostics.recordAutoStart(
                    method = "full-screen intent",
                    result = "blocked",
                    reason = "$reason (FSI permission denied)",
                )
                return
            }
            runCatching {
                LyricsNotificationHelper.ensureChannels(context)
                val nm = context.getSystemService(NotificationManager::class.java)
                val notification = LyricsNotificationHelper.buildLaunchFullScreenNotification(
                    context = context,
                    songSubText = songSubText,
                )
                nm?.notify(LyricsNotificationHelper.NOTIFICATION_ID_LAUNCH, notification)
            }.onSuccess {
                LockScreenDiagnostics.recordAutoStart(
                    method = "full-screen intent",
                    result = "posted",
                    reason = reason,
                )
            }.onFailure { t ->
                LockScreenDiagnostics.recordAutoStart(
                    method = "full-screen intent",
                    result = "failed",
                    reason = "$reason (${t.javaClass.simpleName})",
                )
            }
        }
    }
}
