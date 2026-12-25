package com.example.service

import android.app.NotificationManager
import android.content.Context
import com.example.data.model.NowPlaying
import com.example.data.settings.AppSettings
import com.example.util.PermissionHelper
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * In-process diagnostics holder powering the Setup card status lines and Copy action.
 * Never throws on the UI thread.
 */
object LockScreenDiagnostics {

    private val _lastAutoStart = MutableStateFlow("None yet")
    val lastAutoStart: StateFlow<String> = _lastAutoStart.asStateFlow()

    private val _notificationStatus = MutableStateFlow("Not posted yet (service stopped)")
    val notificationStatus: StateFlow<String> = _notificationStatus.asStateFlow()

    fun recordAutoStart(method: String, result: String, reason: String) {
        val time = runCatching {
            SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
        }.getOrDefault("--:--:--")
        _lastAutoStart.value = "$time, $method, $result, $reason"
    }

    fun recordNotificationStatus(status: String) {
        _notificationStatus.value = status
    }

    fun buildCopyReport(
        lastAutoStartText: String = _lastAutoStart.value,
        notificationStatusText: String = _notificationStatus.value,
    ): String {
        return buildString {
            appendLine("Last auto-start: $lastAutoStartText")
            append("Lyric notification: $notificationStatusText")
        }
    }

    fun diagnoseNotificationBlockReason(
        context: Context,
        settings: AppSettings,
        nowPlaying: NowPlaying,
    ): String? {
        if (!settings.ongoingNotificationEnabled) {
            return "Blocked (Lyric notification setting is off)"
        }
        if (!PermissionHelper.isPostNotificationsGranted(context)) {
            return "Blocked (POST_NOTIFICATIONS denied)"
        }
        if (!PermissionHelper.areNotificationsEnabled(context)) {
            return "Blocked (App notifications disabled)"
        }
        val channelBlocked = runCatching {
            val nm = context.getSystemService(NotificationManager::class.java)
            val channel = nm?.getNotificationChannel(LyricsNotificationHelper.CHANNEL_LIVE_LYRICS)
            channel != null && channel.importance == NotificationManager.IMPORTANCE_NONE
        }.getOrDefault(false)
        if (channelBlocked) {
            return "Blocked (Live Synced Lyrics channel blocked)"
        }
        if (!nowPlaying.hasTrack) {
            return "Blocked (No active track)"
        }
        if (!settings.isPackageAllowed(nowPlaying.packageName)) {
            return "Blocked (App not in allowlist)"
        }
        if (!nowPlaying.isPlaying) {
            return "Blocked (Playback paused)"
        }
        return null
    }
}
