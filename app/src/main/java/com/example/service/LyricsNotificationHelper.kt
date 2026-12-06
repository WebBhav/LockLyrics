package com.example.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import com.example.data.lyrics.LyricsResult
import com.example.domain.sync.SyncState
import com.example.ui.lockscreen.LockScreenLyricsActivity

data class LyricNotificationContent(
    val title: String,
    val text: String,
    val subText: String,
    val trackKey: String,
    val isPlaying: Boolean,
)

object LyricsNotificationFormatter {

    fun format(
        syncState: SyncState,
        loadingLabel: String = "Finding lyrics…",
        noLyricsLabel: String = "No lyrics found",
        instrumentalLabel: String = "Instrumental track",
        introLabel: String = "♪ …",
        endOfLyricsLabel: String = "♪",
        unsyncedHintLabel: String = "Tap to view full unsynced lyrics",
    ): LyricNotificationContent {
        val track = syncState.nowPlaying
        val songLabel = buildSongSubText(track.title, track.artist)
        val trackKey = "${track.packageName}|${track.title}|${track.artist}|${track.durationMs}"

        if (!track.hasTrack) {
            return LyricNotificationContent(
                title = "LockLyrics",
                text = "Waiting for music playback",
                subText = "",
                trackKey = trackKey,
                isPlaying = false,
            )
        }

        val (title, text) = when {
            syncState.isSynced -> {
                val current = syncState.currentLine?.text
                val next = syncState.nextLine?.text
                when {
                    current != null -> current to (next ?: endOfLyricsLabel)
                    else -> introLabel to (syncState.lines.firstOrNull()?.text ?: "")
                }
            }

            syncState.isPlainOnly -> {
                val firstLine = syncState.plainLines.firstOrNull().orEmpty()
                val secondLine = syncState.plainLines.getOrNull(1) ?: unsyncedHintLabel
                firstLine.ifBlank { track.title } to secondLine
            }

            syncState.lyricsResult is LyricsResult.Loading -> {
                track.title to loadingLabel
            }

            syncState.lyricsResult is LyricsResult.NotFound -> {
                val label = if (syncState.lyricsResult.instrumental) {
                    instrumentalLabel
                } else {
                    noLyricsLabel
                }
                track.title to label
            }

            else -> {
                track.title to track.artist
            }
        }

        return LyricNotificationContent(
            title = title,
            text = text,
            subText = songLabel,
            trackKey = trackKey,
            isPlaying = track.isPlaying,
        )
    }

    private fun buildSongSubText(title: String, artist: String): String {
        return when {
            title.isNotBlank() && artist.isNotBlank() -> "$title · $artist"
            title.isNotBlank() -> title
            else -> artist
        }
    }
}

object LyricsNotificationHelper {

    const val CHANNEL_LIVE_LYRICS = "lock_lyrics_live_channel"
    const val CHANNEL_FULLSCREEN_LYRICS = "lock_lyrics_fullscreen_channel"
    const val NOTIFICATION_ID_LIVE = 4001
    const val NOTIFICATION_ID_FULLSCREEN = 4002

    const val EXTRA_OPEN_LYRICS = "com.example.extra.OPEN_LYRICS"
    const val EXTRA_OPEN_SETTINGS = "com.example.extra.OPEN_SETTINGS"
    const val ACTION_STOP_SERVICE = "com.example.action.STOP_LYRICS_SERVICE"
    const val ACTION_MEDIA_PREVIOUS = "com.example.action.MEDIA_PREVIOUS"
    const val ACTION_MEDIA_PLAY_PAUSE = "com.example.action.MEDIA_PLAY_PAUSE"
    const val ACTION_MEDIA_NEXT = "com.example.action.MEDIA_NEXT"

    fun ensureChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)

        val liveChannel = NotificationChannel(
            CHANNEL_LIVE_LYRICS,
            context.getString(R.string.notif_channel_live_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = context.getString(R.string.notif_channel_live_desc)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            setShowBadge(false)
            enableLights(false)
            enableVibration(false)
            setSound(null, null)
        }

        val fullScreenChannel = NotificationChannel(
            CHANNEL_FULLSCREEN_LYRICS,
            context.getString(R.string.notif_channel_fullscreen_name),
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = context.getString(R.string.notif_channel_fullscreen_desc)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            setShowBadge(false)
            enableLights(false)
            enableVibration(false)
            setSound(null, null)
        }

        nm.createNotificationChannel(liveChannel)
        nm.createNotificationChannel(fullScreenChannel)
    }

    fun buildLiveLyricsNotification(
        context: Context,
        content: LyricNotificationContent,
        albumArt: Bitmap?,
        openLockScreenActivityOnTap: Boolean,
    ): Notification {
        val tapPendingIntent = if (openLockScreenActivityOnTap) {
            createLockScreenPendingIntent(context)
        } else {
            createOpenLyricsPendingIntent(context)
        }

        val prevPendingIntent = createServiceActionPendingIntent(context, ACTION_MEDIA_PREVIOUS, 104)
        val playPausePendingIntent = createServiceActionPendingIntent(context, ACTION_MEDIA_PLAY_PAUSE, 105)
        val nextPendingIntent = createServiceActionPendingIntent(context, ACTION_MEDIA_NEXT, 106)

        val playPauseIcon = if (content.isPlaying) {
            android.R.drawable.ic_media_pause
        } else {
            android.R.drawable.ic_media_play
        }
        val playPauseLabel = context.getString(
            if (content.isPlaying) R.string.notif_action_pause else R.string.notif_action_play
        )

        val builder = NotificationCompat.Builder(context, CHANNEL_LIVE_LYRICS)
            .setSmallIcon(R.drawable.ic_notification_lyrics)
            .setContentTitle(content.title)
            .setContentText(content.text)
            .setSubText(content.subText.takeIf { it.isNotBlank() })
            .setStyle(
                NotificationCompat.BigTextStyle()
                    .setBigContentTitle(content.title)
                    .bigText(content.text)
                    .setSummaryText(content.subText.takeIf { it.isNotBlank() })
            )
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setShowWhen(false)
            .setContentIntent(tapPendingIntent)
            .addAction(
                android.R.drawable.ic_media_previous,
                context.getString(R.string.notif_action_previous),
                prevPendingIntent,
            )
            .addAction(
                playPauseIcon,
                playPauseLabel,
                playPausePendingIntent,
            )
            .addAction(
                android.R.drawable.ic_media_next,
                context.getString(R.string.notif_action_next),
                nextPendingIntent,
            )

        if (albumArt != null) {
            builder.setLargeIcon(albumArt)
        }

        return builder.build()
    }

    private fun createServiceActionPendingIntent(
        context: Context,
        action: String,
        requestCode: Int,
    ): PendingIntent {
        val intent = Intent(context, LyricsForegroundService::class.java).apply {
            this.action = action
        }
        return PendingIntent.getService(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    fun buildMinimalStandbyNotification(
        context: Context,
        songSubText: String,
    ): Notification {
        val stopIntent = Intent(context, LyricsForegroundService::class.java).apply {
            action = ACTION_STOP_SERVICE
        }
        val stopPendingIntent = PendingIntent.getService(
            context,
            102,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        return NotificationCompat.Builder(context, CHANNEL_LIVE_LYRICS)
            .setSmallIcon(R.drawable.ic_notification_lyrics)
            .setContentTitle(context.getString(R.string.notif_minimal_title))
            .setContentText(songSubText.ifBlank { context.getString(R.string.notif_minimal_text) })
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setShowWhen(false)
            .setContentIntent(createLockScreenPendingIntent(context))
            .addAction(
                0,
                context.getString(R.string.notif_action_stop),
                stopPendingIntent,
            )
            .build()
    }

    /**
     * Builds the high-priority full-screen intent notification that surfaces
     * [LockScreenLyricsActivity] over the lock screen when music is playing.
     */
    fun buildFullScreenLaunchNotification(
        context: Context,
        trackTitle: String,
        trackArtist: String,
        albumArt: Bitmap?,
        allowFullScreenIntent: Boolean,
    ): Notification {
        val lockScreenPendingIntent = createLockScreenPendingIntent(context)
        val subText = listOf(trackTitle, trackArtist).filter { it.isNotBlank() }.joinToString(" · ")

        val builder = NotificationCompat.Builder(context, CHANNEL_FULLSCREEN_LYRICS)
            .setSmallIcon(R.drawable.ic_notification_lyrics)
            .setContentTitle(trackTitle.ifBlank { context.getString(R.string.app_name) })
            .setContentText(context.getString(R.string.notif_fullscreen_tap_hint))
            .setSubText(subText.takeIf { it.isNotBlank() })
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setShowWhen(false)
            .setContentIntent(lockScreenPendingIntent)

        if (allowFullScreenIntent) {
            builder.setFullScreenIntent(lockScreenPendingIntent, true)
        }

        if (albumArt != null) {
            builder.setLargeIcon(albumArt)
        }

        return builder.build()
    }

    fun createLockScreenPendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, LockScreenLyricsActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        return PendingIntent.getActivity(
            context,
            103,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    fun createOpenLyricsPendingIntent(context: Context): PendingIntent {
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_LYRICS, true)
        }
        return PendingIntent.getActivity(
            context,
            101,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
