package com.example.service

import android.content.ComponentName
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.util.Log
import com.example.LockLyricsApp
import com.example.data.media.NowPlayingRepository
import com.example.data.model.NowPlaying
import com.example.data.settings.AppSettings
import com.example.data.settings.SettingsRepository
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

    private lateinit var mediaSessionManager: MediaSessionManager
    private lateinit var componentName: ComponentName
    private lateinit var nowPlayingRepository: NowPlayingRepository
    private lateinit var settingsRepository: SettingsRepository

    private var currentSettings: AppSettings = AppSettings()
    private val trackedControllers = linkedMapOf<MediaSession.Token, MediaController>()
    private val controllerCallbacks = linkedMapOf<MediaSession.Token, MediaController.Callback>()
    private var isSessionsListenerRegistered = false

    val nowPlaying: StateFlow<NowPlaying>
        get() = nowPlayingRepository.nowPlaying

    override fun onCreate() {
        super.onCreate()
        val container = (application as LockLyricsApp).container
        nowPlayingRepository = container.nowPlayingRepository
        settingsRepository = container.settingsRepository
        mediaSessionManager = getSystemService(MediaSessionManager::class.java)
        componentName = ComponentName(this, NowPlayingListenerService::class.java)

        serviceScope.launch {
            settingsRepository.settings.collect { updated ->
                currentSettings = updated
                evaluateAndPublishActiveSession()
            }
        }
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        nowPlayingRepository.setListenerConnected(true)
        registerActiveSessionsListener()
        refreshActiveSessions()
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        unregisterActiveSessionsListener()
        clearTrackedControllers()
        nowPlayingRepository.setListenerConnected(false)
    }

    override fun onDestroy() {
        unregisterActiveSessionsListener()
        clearTrackedControllers()
        nowPlayingRepository.setListenerConnected(false)
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onActiveSessionsChanged(controllers: MutableList<MediaController>?) {
        syncTrackedControllers(controllers.orEmpty())
        evaluateAndPublishActiveSession()
    }

    private fun registerActiveSessionsListener() {
        if (isSessionsListenerRegistered) return
        try {
            mediaSessionManager.addOnActiveSessionsChangedListener(this, componentName)
            isSessionsListenerRegistered = true
        } catch (se: SecurityException) {
            Log.w(TAG, "Notification access revoked while registering media session listener", se)
            nowPlayingRepository.setListenerConnected(false)
        }
    }

    private fun unregisterActiveSessionsListener() {
        if (!isSessionsListenerRegistered) return
        try {
            mediaSessionManager.removeOnActiveSessionsChangedListener(this)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to unregister active sessions listener", e)
        } finally {
            isSessionsListenerRegistered = false
        }
    }

    private fun refreshActiveSessions() {
        try {
            val active = mediaSessionManager.getActiveSessions(componentName)
            syncTrackedControllers(active)
            evaluateAndPublishActiveSession()
        } catch (se: SecurityException) {
            Log.w(TAG, "Missing notification listener permission to read active sessions", se)
            nowPlayingRepository.setListenerConnected(false)
        }
    }

    private fun syncTrackedControllers(activeControllers: List<MediaController>) {
        nowPlayingRepository.recordDetectedPackages(
            activeControllers.mapNotNull { it.packageName }.filter { it.isNotBlank() }.toSet()
        )

        val incomingTokens = activeControllers.map { it.sessionToken }.toSet()

        // Unregister controllers that are no longer active
        val staleTokens = trackedControllers.keys.filterNot { it in incomingTokens }
        for (token in staleTokens) {
            val controller = trackedControllers.remove(token)
            val callback = controllerCallbacks.remove(token)
            if (controller != null && callback != null) {
                runCatching { controller.unregisterCallback(callback) }
            }
        }

        // Register callbacks for newly discovered sessions so we catch Play transitions immediately
        for (controller in activeControllers) {
            val token = controller.sessionToken
            if (token in trackedControllers) continue

            val callback = object : MediaController.Callback() {
                override fun onMetadataChanged(metadata: MediaMetadata?) {
                    evaluateAndPublishActiveSession()
                }

                override fun onPlaybackStateChanged(state: PlaybackState?) {
                    evaluateAndPublishActiveSession()
                }

                override fun onSessionDestroyed() {
                    trackedControllers.remove(token)
                    controllerCallbacks.remove(token)
                    evaluateAndPublishActiveSession()
                }
            }

            trackedControllers[token] = controller
            controllerCallbacks[token] = callback
            runCatching { controller.registerCallback(callback) }
                .onFailure { Log.w(TAG, "Could not register callback for ${controller.packageName}", it) }
        }
    }

    private fun clearTrackedControllers() {
        for ((token, controller) in trackedControllers) {
            val callback = controllerCallbacks[token]
            if (callback != null) {
                runCatching { controller.unregisterCallback(callback) }
            }
        }
        trackedControllers.clear()
        controllerCallbacks.clear()
    }

    private fun evaluateAndPublishActiveSession() {
        val allowedControllers = trackedControllers.values.filter { controller ->
            val pkg = controller.packageName ?: return@filter false
            pkg != packageName && currentSettings.isPackageAllowed(pkg)
        }

        if (allowedControllers.isEmpty()) {
            nowPlayingRepository.updateNowPlaying(NowPlaying.Empty)
            if (nowPlayingRepository.isForegroundServiceRunning.value) {
                LyricsForegroundService.stop(this)
            }
            return
        }

        // Prefer a session that is actively playing, then buffering, then first with valid title
        val selected = allowedControllers.firstOrNull { controller ->
            controller.playbackState?.state == PlaybackState.STATE_PLAYING
        } ?: allowedControllers.firstOrNull { controller ->
            controller.playbackState?.state == PlaybackState.STATE_BUFFERING
        } ?: allowedControllers.firstOrNull { controller ->
            controller.extractTitle().isNotBlank()
        } ?: allowedControllers.first()

        val published = selected.toNowPlaying()
        nowPlayingRepository.updateNowPlaying(published)

        val anyLockModeEnabled = currentSettings.ongoingNotificationEnabled ||
            currentSettings.lockScreenActivityEnabled
        if (published.isPlaying &&
            published.hasTrack &&
            anyLockModeEnabled &&
            !nowPlayingRepository.isForegroundServiceRunning.value
        ) {
            LyricsForegroundService.start(this)
        }
    }

    private fun MediaController.extractTitle(): String {
        val meta = metadata ?: return ""
        return meta.getString(MediaMetadata.METADATA_KEY_TITLE)
            ?.takeIf { it.isNotBlank() }
            ?: meta.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
                ?.takeIf { it.isNotBlank() }
            ?: ""
    }

    private fun MediaController.toNowPlaying(): NowPlaying {
        val meta = metadata
        val state = playbackState
        val title = extractTitle()
        val artist = meta?.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?.takeIf { it.isNotBlank() }
            ?: meta?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
                ?.takeIf { it.isNotBlank() }
            ?: ""
        val album = meta?.getString(MediaMetadata.METADATA_KEY_ALBUM).orEmpty()
        val durationMs = (meta?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L).coerceAtLeast(0L)
        val albumArt = meta?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: meta?.getBitmap(MediaMetadata.METADATA_KEY_ART)

        val isPlaying = state?.state == PlaybackState.STATE_PLAYING
        val positionMs = (state?.position ?: 0L).coerceAtLeast(0L)
        val rawUpdateTime = state?.lastPositionUpdateTime ?: 0L
        val lastUpdateTime = if (rawUpdateTime > 0L) rawUpdateTime else SystemClock.elapsedRealtime()
        val speed = state?.playbackSpeed?.takeIf { it > 0f } ?: if (isPlaying) 1f else 0f

        return NowPlaying(
            packageName = packageName.orEmpty(),
            title = title,
            artist = artist,
            album = album,
            durationMs = durationMs,
            isPlaying = isPlaying,
            positionMs = positionMs,
            lastPositionUpdateTime = lastUpdateTime,
            playbackSpeed = speed,
            albumArt = albumArt,
        )
    }

    companion object {
        private const val TAG = "NowPlayingListener"
    }
}
