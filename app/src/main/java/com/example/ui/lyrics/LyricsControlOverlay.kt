package com.example.ui.lyrics

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.lyrics.SongOffsetRepository
import com.example.data.media.PlaybackCapabilities
import com.example.domain.sync.LyricLineNavigator
import com.example.domain.sync.SyncState
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.OutfitFontFamily

@Immutable
data class LyricsControlActions(
    val onPlayPause: () -> Unit = {},
    val onSkipPrevious: () -> Unit = {},
    val onSkipNext: () -> Unit = {},
    val onSeekBackward10s: () -> Unit = {},
    val onSeekForward10s: () -> Unit = {},
    val onPreviousLyricLine: () -> Unit = {},
    val onNextLyricLine: () -> Unit = {},
    val onAdjustOffset: (deltaMs: Int) -> Unit = {},
    val onResetOffset: () -> Unit = {},
    val onRetryLyrics: (() -> Unit)? = null,
    val onClose: (() -> Unit)? = null,
    val onOpenSettings: (() -> Unit)? = null,
)

/**
 * Full-screen tap-to-reveal translucent control overlay used on the lock screen (and optionally
 * in Word trail preview). Tapping any empty area calls [onDismiss], while interacting with any
 * control calls [onUserInteraction] to keep the 4-second auto-hide timer alive.
 */
@Composable
fun LyricsControlOverlay(
    visible: Boolean,
    syncState: SyncState,
    capabilities: PlaybackCapabilities,
    actions: LyricsControlActions,
    onDismiss: () -> Unit,
    onUserInteraction: () -> Unit,
    modifier: Modifier = Modifier,
    applySafeDrawingInsets: Boolean = true,
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = modifier.fillMaxSize(),
    ) {
        val backdropInteraction = remember { MutableInteractionSource() }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colorStops = arrayOf(
                            0.0f to Color(0xBB05070C),
                            0.32f to Color(0x4005070C),
                            0.62f to Color(0x6605070C),
                            1.0f to Color(0xDD05070C),
                        )
                    )
                )
                .clickable(
                    interactionSource = backdropInteraction,
                    indication = null,
                    onClick = onDismiss,
                )
                .then(
                    if (applySafeDrawingInsets) {
                        Modifier.windowInsetsPadding(WindowInsets.safeDrawing)
                    } else {
                        Modifier
                    }
                )
                .testTag("lyrics_control_overlay"),
        ) {
            // Top bar: Settings, Track info, Close
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .widthIn(max = 680.dp)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                if (actions.onOpenSettings != null) {
                    Surface(
                        shape = CircleShape,
                        color = Color(0x88101622),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
                    ) {
                        IconButton(
                            onClick = {
                                onUserInteraction()
                                actions.onOpenSettings.invoke()
                            },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("overlay_settings_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Settings,
                                contentDescription = stringResource(R.string.cd_open_settings),
                                tint = Color.White,
                            )
                        }
                    }
                } else {
                    Spacer(modifier = Modifier.size(48.dp))
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    val nowPlaying = syncState.nowPlaying
                    if (nowPlaying.hasTrack) {
                        Text(
                            text = nowPlaying.title,
                            fontFamily = OutfitFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 15.sp,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                        )
                        if (nowPlaying.artist.isNotBlank()) {
                            Text(
                                text = nowPlaying.artist,
                                style = MaterialTheme.typography.labelMedium,
                                color = Color.White.copy(alpha = 0.72f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }

                if (actions.onClose != null) {
                    Surface(
                        shape = CircleShape,
                        color = Color(0x88101622),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
                    ) {
                        IconButton(
                            onClick = {
                                onUserInteraction()
                                actions.onClose.invoke()
                            },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("overlay_close_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = stringResource(R.string.cd_close_lyrics),
                                tint = Color.White,
                            )
                        }
                    }
                } else {
                    Spacer(modifier = Modifier.size(48.dp))
                }
            }

            // Bottom translucent controls panel
            LyricsControlsDock(
                syncState = syncState,
                capabilities = capabilities,
                actions = actions,
                onUserInteraction = onUserInteraction,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .widthIn(max = 560.dp)
                    .padding(horizontal = 16.dp, vertical = 16.dp),
            )
        }
    }
}

/**
 * Reusable translucent dock containing:
 * - Transport buttons (Previous track, Seek -10s, Play/Pause, Seek +10s, Next track)
 * - Previous / Next lyric line seek buttons (disabled with hint when player can't seek)
 * - Per-song timing offset controls (-50 ms, readout, +50 ms, Reset)
 */
@Composable
fun LyricsControlsDock(
    syncState: SyncState,
    capabilities: PlaybackCapabilities,
    actions: LyricsControlActions,
    onUserInteraction: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val nowPlaying = syncState.nowPlaying
    val hasPrevLine = LyricLineNavigator.previousLineSeekTargetMs(
        lines = syncState.lines,
        currentIndex = syncState.currentIndex,
        songOffsetMs = syncState.offsetMs,
    ) != null
    val hasNextLine = LyricLineNavigator.nextLineSeekTargetMs(
        lines = syncState.lines,
        currentIndex = syncState.currentIndex,
        songOffsetMs = syncState.offsetMs,
    ) != null
    val canLineSeek = syncState.isSynced && capabilities.canSeekTo
    val showSeekUnsupportedHint = nowPlaying.hasTrack &&
        capabilities.hasActiveController &&
        !capabilities.canSeekTo

    val consumeTap = remember { MutableInteractionSource() }

    Surface(
        modifier = modifier
            .clickable(
                interactionSource = consumeTap,
                indication = null,
                onClick = onUserInteraction,
            )
            .testTag("lyrics_controls_dock"),
        shape = RoundedCornerShape(26.dp),
        color = Color(0xCC0D121C),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Row 1: Transport & +-10s Seek
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ControlCircleButton(
                    icon = Icons.Rounded.SkipPrevious,
                    contentDescription = stringResource(R.string.cd_previous_track),
                    enabled = capabilities.canSkipToPrevious,
                    onClick = {
                        onUserInteraction()
                        actions.onSkipPrevious()
                    },
                    testTag = "control_prev_track",
                )
                ControlCircleButton(
                    icon = Icons.Rounded.Replay10,
                    contentDescription = stringResource(R.string.cd_seek_back_10s),
                    enabled = capabilities.canSeekTo && nowPlaying.hasTrack,
                    onClick = {
                        onUserInteraction()
                        actions.onSeekBackward10s()
                    },
                    testTag = "control_seek_back_10s",
                )

                val playPauseEnabled = capabilities.hasActiveController &&
                    (if (nowPlaying.isPlaying) capabilities.canPause else capabilities.canPlay || capabilities.canPlayPause)
                Surface(
                    shape = CircleShape,
                    color = if (playPauseEnabled) {
                        ElectricCyan
                    } else {
                        Color.White.copy(alpha = 0.16f)
                    },
                ) {
                    IconButton(
                        onClick = {
                            onUserInteraction()
                            actions.onPlayPause()
                        },
                        enabled = playPauseEnabled,
                        modifier = Modifier
                            .size(56.dp)
                            .testTag("control_play_pause"),
                    ) {
                        Icon(
                            imageVector = if (nowPlaying.isPlaying) {
                                Icons.Rounded.Pause
                            } else {
                                Icons.Rounded.PlayArrow
                            },
                            contentDescription = stringResource(
                                if (nowPlaying.isPlaying) R.string.cd_pause else R.string.cd_play
                            ),
                            tint = if (playPauseEnabled) Color(0xFF061018) else Color.White.copy(alpha = 0.42f),
                            modifier = Modifier.size(30.dp),
                        )
                    }
                }

                ControlCircleButton(
                    icon = Icons.Rounded.Forward10,
                    contentDescription = stringResource(R.string.cd_seek_forward_10s),
                    enabled = capabilities.canSeekTo && nowPlaying.hasTrack,
                    onClick = {
                        onUserInteraction()
                        actions.onSeekForward10s()
                    },
                    testTag = "control_seek_forward_10s",
                )
                ControlCircleButton(
                    icon = Icons.Rounded.SkipNext,
                    contentDescription = stringResource(R.string.cd_next_track),
                    enabled = capabilities.canSkipToNext,
                    onClick = {
                        onUserInteraction()
                        actions.onSkipNext()
                    },
                    testTag = "control_next_track",
                )
            }

            // Row 2: Previous / Next Lyric Line seek
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                LineSeekPillButton(
                    icon = Icons.Rounded.KeyboardArrowUp,
                    label = stringResource(R.string.control_prev_line),
                    enabled = canLineSeek && hasPrevLine,
                    onClick = {
                        onUserInteraction()
                        actions.onPreviousLyricLine()
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("control_prev_line"),
                )
                LineSeekPillButton(
                    icon = Icons.Rounded.KeyboardArrowDown,
                    label = stringResource(R.string.control_next_line),
                    enabled = canLineSeek && hasNextLine,
                    onClick = {
                        onUserInteraction()
                        actions.onNextLyricLine()
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("control_next_line"),
                )
            }

            if (showSeekUnsupportedHint) {
                Text(
                    text = stringResource(R.string.control_seek_unsupported_note),
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.58f),
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("control_seek_unsupported_note"),
                )
            }

            // Row 3: Per-song lyric timing (-50ms / readout / +50ms / Reset)
            val canAdjustOffset = syncState.songKey.isNotBlank()
            val formattedOffset = formatSignedOffsetMs(syncState.offsetMs)
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = Color.White.copy(alpha = 0.06f),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.10f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    IconButton(
                        onClick = {
                            onUserInteraction()
                            actions.onAdjustOffset(-SongOffsetRepository.STEP_MS)
                        },
                        enabled = canAdjustOffset && syncState.offsetMs > SongOffsetRepository.MIN_OFFSET_MS,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("control_offset_minus"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Remove,
                            contentDescription = stringResource(R.string.cd_offset_minus_50),
                            tint = if (canAdjustOffset) Color.White else Color.White.copy(alpha = 0.35f),
                        )
                    }

                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(
                            text = stringResource(R.string.control_song_offset_label),
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.62f),
                        )
                        Text(
                            text = formattedOffset,
                            fontFamily = JetBrainsMonoFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 14.sp,
                            color = if (syncState.offsetMs != 0) ElectricCyan else Color.White,
                            modifier = Modifier.testTag("control_offset_value"),
                        )
                    }

                    IconButton(
                        onClick = {
                            onUserInteraction()
                            actions.onAdjustOffset(SongOffsetRepository.STEP_MS)
                        },
                        enabled = canAdjustOffset && syncState.offsetMs < SongOffsetRepository.MAX_OFFSET_MS,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("control_offset_plus"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = stringResource(R.string.cd_offset_plus_50),
                            tint = if (canAdjustOffset) Color.White else Color.White.copy(alpha = 0.35f),
                        )
                    }

                    IconButton(
                        onClick = {
                            onUserInteraction()
                            actions.onResetOffset()
                        },
                        enabled = canAdjustOffset && syncState.offsetMs != 0,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("control_offset_reset"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.RestartAlt,
                            contentDescription = stringResource(R.string.cd_offset_reset),
                            tint = if (canAdjustOffset && syncState.offsetMs != 0) {
                                Color.White
                            } else {
                                Color.White.copy(alpha = 0.32f)
                            },
                        )
                    }
                }
            }

            // Row 4: Retry lyrics (clears cached result for current song and refetches)
            if (actions.onRetryLyrics != null && nowPlaying.hasTrack) {
                LineSeekPillButton(
                    icon = Icons.Rounded.Refresh,
                    label = stringResource(R.string.action_retry_lyrics),
                    enabled = true,
                    onClick = {
                        onUserInteraction()
                        actions.onRetryLyrics.invoke()
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("control_retry_lyrics"),
                )
            }
        }
    }
}

@Composable
private fun ControlCircleButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    enabled: Boolean,
    onClick: () -> Unit,
    testTag: String,
) {
    IconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = if (enabled) 0.10f else 0.04f))
            .testTag(testTag),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (enabled) Color.White else Color.White.copy(alpha = 0.32f),
            modifier = Modifier.size(24.dp),
        )
    }
}

@Composable
private fun LineSeekPillButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.height(48.dp),
        shape = RoundedCornerShape(14.dp),
        color = Color.White.copy(alpha = if (enabled) 0.10f else 0.04f),
        border = BorderStroke(
            width = 1.dp,
            color = Color.White.copy(alpha = if (enabled) 0.14f else 0.06f),
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (enabled) ElectricCyan else Color.White.copy(alpha = 0.32f),
                modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = if (enabled) Color.White else Color.White.copy(alpha = 0.38f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

internal fun formatSignedOffsetMs(offsetMs: Int): String {
    return when {
        offsetMs > 0 -> "+$offsetMs ms"
        else -> "$offsetMs ms"
    }
}
