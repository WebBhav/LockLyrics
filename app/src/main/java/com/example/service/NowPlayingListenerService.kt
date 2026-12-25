package com.example.service

import android.content.ComponentName
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import com.example.LockLyricsApp
import com.example.data.media.ControlsRepository
import com.example.data.media.NowPlayingRepository
import com.example.data.model.NowPlaying
import com.example.data.settings.AppSettings
import com.example.data.settings.SettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

class NowPlayingListenerService :
    NotificationListenerService(),
    MediaSessionManager.OnActiveSessionsChangedListener {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var mediaSessionManager: MediaSessionManager? = null
    private var componentName: ComponentName? = null
    private var nowPlayingRepository: NowPlayingRepository? = null
    private var controlsRepository: ControlsRepository? = null
    private var settingsRepository: SettingsRepository? = null

    private var currentSettings: AppSettings = AppSettings()
    private val trackedControllers = linkedMapOf<MediaSession.Token, MediaController>()
    private val controllerCallbacks = linkedMapOf<MediaSession.Token, MediaController.Callback>()
    private var isSessionsListenerRegistered = false

    val nowPlaying: StateFlow<NowPlaying>
        get() = checkNotNull(nowPlayingRepository).nowPlaying

    override fun onCreate() {
        super.onCreate()
        try {
            val container = (application as LockLyricsApp).container
            nowPlayingRepository = container.nowPlayingRepository
            controlsRepository = container.controlsRepository
            settingsRepository = container.settingsRepository
            mediaSessionManager = getSystemService(MediaSessionManager::class.java)
            componentName = ComponentName(this, NowPlayingListenerService::class.java)

            serviceScope.launch {
                try {
                    container.settingsRepository.settings.collect { updated ->
                        currentSettings = updated
                        val anyEnabled = updated.ongoingNotificationEnabled || updated.lockScreenActivityEnabled
                        evaluateAndPublishActiveSession(allowStartForegroundService = anyEnabled)
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    Log.e(TAG, "Error collecting settings in NowPlayingListenerService", t)
                }
            }
        } catch (t: Throwable) {
            Log.e(TAG, "Error in NowPlayingListenerService.onCreate", t)
        }
    }

    override fun onListenerConnected() {
        try {
            super.onListenerConnected()
            nowPlayingRepository?.setListenerConnected(true)
            registerActiveSessionsListener()
            // Start foreground service if music is already playing when listener connects/rebinds
            refreshActiveSessions(allowStartForegroundService = true)
        } catch (t: Throwable) {
            Log.e(TAG, "Error in onListenerConnected", t)
        }
    }

    override fun onListenerDisconnected() {
        try {
            super.onListenerDisconnected()
            unregisterActiveSessionsListener()
            clearTrackedControllers()
            controlsRepository?.setActiveController(null)
            nowPlayingRepository?.setListenerConnected(false)
        } catch (t: Throwable) {
            Log.e(TAG, "Error in onListenerDisconnected", t)
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        try {
            super.onNotificationPosted(sbn)
        } catch (t: Throwable) {
            Log.e(TAG, "Error in onNotificationPosted", t)
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        try {
            super.onNotificationRemoved(sbn)
        } catch (t: Throwable) {
            Log.e(TAG, "Error in onNotificationRemoved", t)
        }
    }

    override fun onDestroy() {
        try {
            unregisterActiveSessionsListener()
            clearTrackedControllers()
            controlsRepository?.setActiveController(null)
            nowPlayingRepository?.setListenerConnected(false)
            serviceScope.cancel()
        } catch (t: Throwable) {
            Log.e(TAG, "Error in onDestroy", t)
        } finally {
            super.onDestroy()
        }
    }

    override fun onActiveSessionsChanged(controllers: MutableList<MediaController>?) {
        try {
            syncTrackedControllers(controllers.orEmpty())
            evaluateAndPublishActiveSession(allowStartForegroundService = true)
        } catch (t: Throwable) {
            Log.e(TAG, "Error in onActiveSessionsChanged", t)
        }
    }

    private fun registerActiveSessionsListener() {
        if (isSessionsListenerRegistered) return
        val manager = mediaSessionManager ?: return
        val component = componentName ?: return
        try {
            manager.addOnActiveSessionsChangedListener(this, component)
            isSessionsListenerRegistered = true
        } catch (se: SecurityException) {
            Log.w(TAG, "Notification access revoked while registering media session listener", se)
            nowPlayingRepository?.setListenerConnected(false)
        } catch (t: Throwable) {
            Log.e(TAG, "Unexpected error registering active sessions listener", t)
        }
    }

    private fun unregisterActiveSessionsListener() {
        if (!isSessionsListenerRegistered) return
        val manager = mediaSessionManager
        try {
            manager?.removeOnActiveSessionsChangedListener(this)
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to unregister active sessions listener", t)
        } finally {
            isSessionsListenerRegistered = false
        }
    }

    private fun refreshActiveSessions(allowStartForegroundService: Boolean) {
        val manager = mediaSessionManager ?: return
        val component = componentName ?: return
        val active = try {
            manager.getActiveSessions(component)
        } catch (se: SecurityException) {
            Log.w(TAG, "Missing notification listener permission to read active sessions", se)
            nowPlayingRepository?.setListenerConnected(false)
            return
        } catch (t: Throwable) {
            Log.e(TAG, "Unexpected error calling getActiveSessions", t)
            return
        }

        try {
            syncTrackedControllers(active.orEmpty())
            evaluateAndPublishActiveSession(allowStartForegroundService = allowStartForegroundService)
        } catch (t: Throwable) {
            Log.e(TAG, "Error processing active sessions", t)
        }
    }

    private fun syncTrackedControllers(activeControllers: List<MediaController>) {
        nowPlayingRepository?.recordDetectedPackages(
            activeControllers.mapNotNull { controller ->
                runCatching { controller.packageName }.getOrNull()
            }.filter { it.isNotBlank() }.toSet()
        )

        val incomingTokens = activeControllers.mapNotNull { controller ->
            runCatching { controller.sessionToken }.getOrNull()
        }.toSet()

        // Unregister controllers that are no longer active
        val staleTokens = trackedControllers.keys.filterNot { it in incomingTokens }
        for (token in staleTokens) {
            val controller = trackedControllers.remove(token)
            val callback = controllerCallbacks.remove(token)
            if (controller != null && callback != null) {
                try {
                    controller.unregisterCallback(callback)
                } catch (t: Throwable) {
                    Log.w(TAG, "Failed to unregister stale controller callback", t)
                }
            }
        }

        // Register callbacks for newly discovered sessions so we catch Play transitions immediately
        for (controller in activeControllers) {
            val token = try {
                controller.sessionToken
            } catch (t: Throwable) {
                Log.w(TAG, "Failed to read sessionToken", t)
                continue
            }
            if (token in trackedControllers) continue

            val callback = object : MediaController.Callback() {
                override fun onMetadataChanged(metadata: MediaMetadata?) {
                    try {
                        evaluateAndPublishActiveSession(allowStartForegroundService = true)
                    } catch (t: Throwable) {
                        Log.e(TAG, "Error in MediaController.Callback.onMetadataChanged", t)
                    }
                }

                override fun onPlaybackStateChanged(state: PlaybackState?) {
                    try {
                        val isPlaying = state?.state == PlaybackState.STATE_PLAYING
                        evaluateAndPublishActiveSession(allowStartForegroundService = isPlaying)
                    } catch (t: Throwable) {
                        Log.e(TAG, "Error in MediaController.Callback.onPlaybackStateChanged", t)
                    }
                }

                override fun onSessionDestroyed() {
                    try {
                        trackedControllers.remove(token)
                        controllerCallbacks.remove(token)
                        evaluateAndPublishActiveSession(allowStartForegroundService = false)
                    } catch (t: Throwable) {
                        Log.e(TAG, "Error in MediaController.Callback.onSessionDestroyed", t)
                    }
                }

                override fun onSessionEvent(event: String, extras: android.os.Bundle?) {
                    try {
                        super.onSessionEvent(event, extras)
                    } catch (t: Throwable) {
                        Log.e(TAG, "Error in MediaController.Callback.onSessionEvent", t)
                    }
                }

                override fun onQueueChanged(queue: MutableList<MediaSession.QueueItem>?) {
                    try {
                        super.onQueueChanged(queue)
                    } catch (t: Throwable) {
                        Log.e(TAG, "Error in MediaController.Callback.onQueueChanged", t)
                    }
                }

                override fun onQueueTitleChanged(title: CharSequence?) {
                    try {
                        super.onQueueTitleChanged(title)
                    } catch (t: Throwable) {
                        Log.e(TAG, "Error in MediaController.Callback.onQueueTitleChanged", t)
                    }
                }

                override fun onExtrasChanged(extras: android.os.Bundle?) {
                    try {
                        super.onExtrasChanged(extras)
                    } catch (t: Throwable) {
                        Log.e(TAG, "Error in MediaController.Callback.onExtrasChanged", t)
                    }
                }

                override fun onAudioInfoChanged(info: MediaController.PlaybackInfo) {
                    try {
                        super.onAudioInfoChanged(info)
                    } catch (t: Throwable) {
                        Log.e(TAG, "Error in MediaController.Callback.onAudioInfoChanged", t)
                    }
                }
            }

            trackedControllers[token] = controller
            controllerCallbacks[token] = callback
            try {
                controller.registerCallback(callback)
            } catch (t: Throwable) {
                Log.w(TAG, "Could not register callback for ${runCatching { controller.packageName }.getOrNull()}", t)
                trackedControllers.remove(token)
                controllerCallbacks.remove(token)
            }
        }
    }

    private fun clearTrackedControllers() {
        for ((token, controller) in trackedControllers) {
            val callback = controllerCallbacks[token]
            if (callback != null) {
                try {
                    controller.unregisterCallback(callback)
                } catch (_: Throwable) {
                    // Ignore cleanup failures
                }
            }
        }
        trackedControllers.clear()
        controllerCallbacks.clear()
    }

    private fun evaluateAndPublishActiveSession(allowStartForegroundService: Boolean) {
        val nowPlayingRepo = nowPlayingRepository ?: return
        val controlsRepo = controlsRepository ?: return

        val allowedControllers = trackedControllers.values.filter { controller ->
            val pkg = runCatching { controller.packageName }.getOrNull() ?: return@filter false
            pkg != packageName && currentSettings.isPackageAllowed(pkg)
        }

        if (allowedControllers.isEmpty()) {
            controlsRepo.setActiveController(null)
            nowPlayingRepo.updateNowPlaying(NowPlaying.Empty)
            if (nowPlayingRepo.isForegroundServiceRunning.value) {
                try {
                    LyricsForegroundService.stop(this)
                } catch (t: Throwable) {
                    Log.w(TAG, "Failed to stop foreground service", t)
                }
            }
            return
        }

        // Prefer a session that is actively playing, then buffering, then first with valid title
        val selected = allowedControllers.firstOrNull { controller ->
            runCatching { controller.playbackState?.state == PlaybackState.STATE_PLAYING }.getOrDefault(false)
        } ?: allowedControllers.firstOrNull { controller ->
            runCatching { controller.playbackState?.state == PlaybackState.STATE_BUFFERING }.getOrDefault(false)
        } ?: allowedControllers.firstOrNull { controller ->
            runCatching { controller.extractTitle().isNotBlank() }.getOrDefault(false)
        } ?: allowedControllers.first()

        controlsRepo.setActiveController(selected)
        val published = selected.toNowPlaying()
        nowPlayingRepo.updateNowPlaying(published)

        val anyLockModeEnabled = currentSettings.ongoingNotificationEnabled ||
            currentSettings.lockScreenActivityEnabled
        if (allowStartForegroundService &&
            published.isPlaying &&
            published.hasTrack &&
            anyLockModeEnabled &&
            !nowPlayingRepo.isForegroundServiceRunning.value
        ) {
            try {
                LyricsForegroundService.start(this)
            } catch (t: Throwable) {
                Log.w(TAG, "Failed to start foreground service on playback PLAYING", t)
            }
        }
    }

    private fun MediaController.extractTitle(): String {
        val meta = runCatching { metadata }.getOrNull() ?: return ""
        return meta.getString(MediaMetadata.METADATA_KEY_TITLE)
            ?.takeIf { it.isNotBlank() }
            ?: meta.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
                ?.takeIf { it.isNotBlank() }
            ?: ""
    }

    private fun MediaController.toNowPlaying(): NowPlaying {
        val meta = runCatching { metadata }.getOrNull()
        val state = runCatching { playbackState }.getOrNull()
        val title = extractTitle()
        val artist = meta?.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?.takeIf { it.isNotBlank() }
            ?: meta?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
                ?.takeIf { it.isNotBlank() }
            ?: ""
        val album = meta?.getString(MediaMetadata.METADATA_KEY_ALBUM).orEmpty()
        val durationMs = (meta?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L).coerceAtLeast(0L)
        val albumArt = runCatching {
            meta?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
                ?: meta?.getBitmap(MediaMetadata.METADATA_KEY_ART)
        }.getOrNull()

        val isPlaying = state?.state == PlaybackState.STATE_PLAYING
        val positionMs = (state?.position ?: 0L).coerceAtLeast(0L)
        val rawUpdateTime = state?.lastPositionUpdateTime ?: 0L
        val lastUpdateTime = if (rawUpdateTime > 0L) rawUpdateTime else SystemClock.elapsedRealtime()
        val speed = state?.playbackSpeed?.takeIf { it > 0f } ?: if (isPlaying) 1f else 0f

        val isrc = runCatching {
            meta?.getString("android.media.metadata.ISRC")
                ?: meta?.getString("isrc")
                ?: meta?.getString("ISRC")
                ?: ""
        }.getOrDefault("").trim()

        return NowPlaying(
            packageName = runCatching { packageName }.getOrNull().orEmpty(),
            title = title,
            artist = artist,
            album = album,
            durationMs = durationMs,
            isPlaying = isPlaying,
            positionMs = positionMs,
            lastPositionUpdateTime = lastUpdateTime,
            playbackSpeed = speed,
            albumArt = albumArt,
            isrc = isrc,
        )
    }

    companion object {
        private const val TAG = "NowPlayingListener"
    }
}
