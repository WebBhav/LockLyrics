package com.example.ui.lyrics

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.PlusJakartaFontFamily
import com.example.ui.theme.SpotifyDarkDivider
import com.example.ui.theme.SpotifyDarkElevated
import com.example.ui.theme.SpotifyDarkSurface
import com.example.ui.theme.SpotifyDarkTextPrimary
import com.example.ui.theme.SpotifyDarkTextSecondary
import com.example.ui.theme.SpotifyDisabledTrack
import com.example.ui.theme.SpotifyGreen
import com.example.ui.theme.SpotifyGreenHighlight
import com.example.ui.theme.SpotifyOnGreen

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
 * Spotify Dark tap-to-reveal control overlay used over the lock screen and in-app lyrics preview.
 * - Portrait: bottom rounded card (`24 dp` top corners, `#181818` at 94%, `16 dp` padding, zero shadow).
 * - Landscape: placed strictly inside the right half with `16 dp` margins and `24 dp` corners so it
 *   never covers the clock on the left half.
 * - Tapping any empty backdrop area dismisses immediately; interacting with any control resets the
 *   4-second auto-hide timer via [onUserInteraction].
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
        val layoutDirection = LocalLayoutDirection.current
        val safePadding = if (applySafeDrawingInsets) {
            WindowInsets.safeDrawing.asPaddingValues()
        } else {
            WindowInsets(0, 0, 0, 0).asPaddingValues()
        }

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.36f))
                .clickable(
                    interactionSource = backdropInteraction,
                    indication = null,
                    onClick = onDismiss,
                )
                .testTag("lyrics_control_overlay"),
        ) {
            val isLandscape = maxWidth > maxHeight

            if (isLandscape) {
                val endInset = safePadding.calculateRightPadding(layoutDirection)
                val topInset = safePadding.calculateTopPadding()
                val bottomInset = safePadding.calculateBottomPadding()

                LyricsControlsDock(
                    syncState = syncState,
                    capabilities = capabilities,
                    actions = actions,
                    onUserInteraction = onUserInteraction,
                    isLandscape = true,
                    showTrackHeader = true,
                    showNavigationActions = true,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .fillMaxWidth(0.5f)
                        .padding(
                            start = 16.dp,
                            top = topInset + 16.dp,
                            end = endInset + 16.dp,
                            bottom = bottomInset + 16.dp,
                        ),
                )
            } else {
                val startInset = safePadding.calculateLeftPadding(layoutDirection)
                val endInset = safePadding.calculateRightPadding(layoutDirection)
                val bottomInset = safePadding.calculateBottomPadding()

                LyricsControlsDock(
                    syncState = syncState,
                    capabilities = capabilities,
                    actions = actions,
                    onUserInteraction = onUserInteraction,
                    isLandscape = false,
                    showTrackHeader = true,
                    showNavigationActions = true,
                    extraBottomContentPadding = bottomInset,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .widthIn(max = 600.dp)
                        .padding(start = startInset, end = endInset),
                )
            }
        }
    }
}

/**
 * Spotify Dark controls panel containing:
 * - Optional track title / artist header
 * - Transport row (`Prev track`, `-10s` pill chip, `56 dp` `#1DB954` circular Play/Pause, `+10s` pill chip, `Next track`)
 * - Previous / Next lyric line pill secondary buttons (white outline, white text)
 * - Lyric timing stepper (`-50 ms` pill, bold white offset value, `+50 ms` pill, `#1ED760` Reset text button)
 * - Pill white-outlined Retry lyrics, Settings, and Close buttons
 */
@Composable
fun LyricsControlsDock(
    syncState: SyncState,
    capabilities: PlaybackCapabilities,
    actions: LyricsControlActions,
    onUserInteraction: () -> Unit = {},
    modifier: Modifier = Modifier,
    isLandscape: Boolean = false,
    showTrackHeader: Boolean = false,
    showNavigationActions: Boolean = false,
    extraBottomContentPadding: androidx.compose.ui.unit.Dp = 0.dp,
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
    val panelShape = if (isLandscape) {
        RoundedCornerShape(24.dp)
    } else {
        RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp, bottomStart = 0.dp, bottomEnd = 0.dp)
    }
    val scrollState = rememberScrollState()

    Surface(
        modifier = modifier
            .clickable(
                interactionSource = consumeTap,
                indication = null,
                onClick = onUserInteraction,
            )
            .testTag("lyrics_controls_dock"),
        shape = panelShape,
        color = SpotifyDarkSurface.copy(alpha = 0.94f),
        shadowElevation = 0.dp,
        tonalElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(scrollState)
                .padding(
                    start = 16.dp,
                    top = 16.dp,
                    end = 16.dp,
                    bottom = 16.dp + extraBottomContentPadding,
                ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (showTrackHeader && nowPlaying.hasTrack) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.Start,
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = nowPlaying.title,
                        fontFamily = PlusJakartaFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        color = SpotifyDarkTextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (nowPlaying.artist.isNotBlank()) {
                        Text(
                            text = nowPlaying.artist,
                            fontFamily = PlusJakartaFontFamily,
                            fontWeight = FontWeight.Normal,
                            fontSize = 13.sp,
                            color = SpotifyDarkTextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            // Row 1: Transport & -10s / +10s Seek chips
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SpotifyIconTransportButton(
                    icon = Icons.Rounded.SkipPrevious,
                    contentDescription = stringResource(R.string.cd_previous_track),
                    enabled = capabilities.canSkipToPrevious,
                    onClick = {
                        onUserInteraction()
                        actions.onSkipPrevious()
                    },
                    testTag = "control_prev_track",
                )

                SpotifySeekChipButton(
                    label = stringResource(R.string.control_seek_minus_10s),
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
                SpotifyPlayPauseButton(
                    isPlaying = nowPlaying.isPlaying,
                    enabled = playPauseEnabled,
                    onClick = {
                        onUserInteraction()
                        actions.onPlayPause()
                    },
                )

                SpotifySeekChipButton(
                    label = stringResource(R.string.control_seek_plus_10s),
                    contentDescription = stringResource(R.string.cd_seek_forward_10s),
                    enabled = capabilities.canSeekTo && nowPlaying.hasTrack,
                    onClick = {
                        onUserInteraction()
                        actions.onSeekForward10s()
                    },
                    testTag = "control_seek_forward_10s",
                )

                SpotifyIconTransportButton(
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

            // Row 2: Previous / Next Lyric Line pill secondary buttons
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                SpotifyOutlinedPillButton(
                    label = stringResource(R.string.control_prev_line),
                    icon = Icons.Rounded.KeyboardArrowUp,
                    enabled = canLineSeek && hasPrevLine,
                    onClick = {
                        onUserInteraction()
                        actions.onPreviousLyricLine()
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("control_prev_line"),
                )
                SpotifyOutlinedPillButton(
                    label = stringResource(R.string.control_next_line),
                    icon = Icons.Rounded.KeyboardArrowDown,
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
                    fontFamily = PlusJakartaFontFamily,
                    fontWeight = FontWeight.Normal,
                    fontSize = 13.sp,
                    color = SpotifyDarkTextSecondary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("control_seek_unsupported_note"),
                )
            }

            // Row 3: Lyric timing stepper (-50 ms, bold white readout, +50 ms, #1ED760 Reset)
            val canAdjustOffset = syncState.songKey.isNotBlank()
            val canMinus = canAdjustOffset && syncState.offsetMs > SongOffsetRepository.MIN_OFFSET_MS
            val canPlus = canAdjustOffset && syncState.offsetMs < SongOffsetRepository.MAX_OFFSET_MS
            val canReset = canAdjustOffset && syncState.offsetMs != 0
            val formattedOffset = formatSignedOffsetMs(syncState.offsetMs)

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = stringResource(R.string.control_song_offset_label),
                        fontFamily = PlusJakartaFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        color = SpotifyDarkTextPrimary,
                    )

                    SpotifyResetTextButton(
                        enabled = canReset,
                        onClick = {
                            onUserInteraction()
                            actions.onResetOffset()
                        },
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SpotifyStepperPillButton(
                        label = stringResource(R.string.control_offset_minus_label),
                        contentDescription = stringResource(R.string.cd_offset_minus_50),
                        enabled = canMinus,
                        onClick = {
                            onUserInteraction()
                            actions.onAdjustOffset(-SongOffsetRepository.STEP_MS)
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("control_offset_minus"),
                    )

                    Text(
                        text = formattedOffset,
                        fontFamily = JetBrainsMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        color = if (canAdjustOffset) SpotifyDarkTextPrimary else SpotifyDisabledTrack,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        modifier = Modifier
                            .widthIn(min = 76.dp)
                            .testTag("control_offset_value"),
                    )

                    SpotifyStepperPillButton(
                        label = stringResource(R.string.control_offset_plus_label),
                        contentDescription = stringResource(R.string.cd_offset_plus_50),
                        enabled = canPlus,
                        onClick = {
                            onUserInteraction()
                            actions.onAdjustOffset(SongOffsetRepository.STEP_MS)
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("control_offset_plus"),
                    )
                }
            }

            // Row 4: Pill white-outlined Retry lyrics, Settings, and Close buttons
            val retryAction = if (nowPlaying.hasTrack) actions.onRetryLyrics else null
            val settingsAction = if (showNavigationActions) actions.onOpenSettings else null
            val closeAction = if (showNavigationActions) actions.onClose else null

            if (retryAction != null || settingsAction != null || closeAction != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (retryAction != null) {
                        SpotifyOutlinedPillButton(
                            label = stringResource(R.string.action_retry_lyrics),
                            icon = Icons.Rounded.Refresh,
                            enabled = true,
                            onClick = {
                                onUserInteraction()
                                retryAction()
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("control_retry_lyrics"),
                        )
                    }
                    if (settingsAction != null) {
                        SpotifyOutlinedPillButton(
                            label = stringResource(R.string.nav_settings),
                            icon = Icons.Outlined.Settings,
                            enabled = true,
                            onClick = {
                                onUserInteraction()
                                settingsAction()
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("overlay_settings_button"),
                        )
                    }
                    if (closeAction != null) {
                        SpotifyOutlinedPillButton(
                            label = stringResource(R.string.action_close),
                            icon = Icons.Rounded.Close,
                            enabled = true,
                            onClick = {
                                onUserInteraction()
                                closeAction()
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("overlay_close_button"),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SpotifyPlayPauseButton(
    isPlaying: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val containerColor = when {
        !enabled -> SpotifyDisabledTrack
        isPressed -> SpotifyGreenHighlight
        else -> SpotifyGreen
    }
    val iconTint = if (enabled) SpotifyOnGreen else SpotifyDarkSurface

    Surface(
        onClick = onClick,
        enabled = enabled,
        interactionSource = interactionSource,
        shape = CircleShape,
        color = containerColor,
        shadowElevation = 0.dp,
        modifier = Modifier
            .size(56.dp)
            .testTag("control_play_pause"),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                contentDescription = stringResource(
                    if (isPlaying) R.string.cd_pause else R.string.cd_play
                ),
                tint = iconTint,
                modifier = Modifier.size(30.dp),
            )
        }
    }
}

@Composable
private fun SpotifyIconTransportButton(
    icon: ImageVector,
    contentDescription: String,
    enabled: Boolean,
    onClick: () -> Unit,
    testTag: String,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val bgColor = if (enabled && isPressed) SpotifyDarkElevated else Color.Transparent
    val tint = if (enabled) SpotifyDarkTextPrimary else SpotifyDisabledTrack

    Surface(
        onClick = onClick,
        enabled = enabled,
        interactionSource = interactionSource,
        shape = CircleShape,
        color = bgColor,
        shadowElevation = 0.dp,
        modifier = Modifier
            .size(48.dp)
            .testTag(testTag),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = tint,
                modifier = Modifier.size(28.dp),
            )
        }
    }
}

@Composable
private fun SpotifySeekChipButton(
    label: String,
    contentDescription: String,
    enabled: Boolean,
    onClick: () -> Unit,
    testTag: String,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val containerColor = when {
        !enabled -> SpotifyDarkDivider.copy(alpha = 0.45f)
        isPressed -> SpotifyDarkElevated
        else -> SpotifyDarkDivider
    }
    val textColor = if (enabled) SpotifyDarkTextPrimary else SpotifyDisabledTrack

    Surface(
        onClick = onClick,
        enabled = enabled,
        interactionSource = interactionSource,
        shape = CircleShape,
        color = containerColor,
        shadowElevation = 0.dp,
        modifier = Modifier
            .defaultMinSize(minWidth = 56.dp, minHeight = 48.dp)
            .semantics { this.contentDescription = contentDescription }
            .testTag(testTag),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(horizontal = 14.dp),
        ) {
            Text(
                text = label,
                fontFamily = PlusJakartaFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 13.sp,
                color = textColor,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun SpotifyStepperPillButton(
    label: String,
    contentDescription: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val containerColor = when {
        !enabled -> Color.Transparent
        isPressed -> SpotifyDarkElevated
        else -> SpotifyDarkDivider
    }
    val borderColor = if (enabled) SpotifyDarkTextPrimary.copy(alpha = 0.24f) else SpotifyDisabledTrack.copy(alpha = 0.5f)
    val textColor = if (enabled) SpotifyDarkTextPrimary else SpotifyDisabledTrack

    Surface(
        onClick = onClick,
        enabled = enabled,
        interactionSource = interactionSource,
        shape = CircleShape,
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
        shadowElevation = 0.dp,
        modifier = modifier
            .height(48.dp)
            .semantics { this.contentDescription = contentDescription },
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(horizontal = 12.dp),
        ) {
            Text(
                text = label,
                fontFamily = PlusJakartaFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 13.sp,
                color = textColor,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun SpotifyResetTextButton(
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val bgColor = if (enabled && isPressed) SpotifyDarkElevated else Color.Transparent
    val textColor = if (enabled) SpotifyGreenHighlight else SpotifyDisabledTrack
    val resetCd = stringResource(R.string.cd_offset_reset)

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .background(bgColor, CircleShape)
            .semantics { contentDescription = resetCd }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = 12.dp)
            .testTag("control_offset_reset"),
    ) {
        Text(
            text = stringResource(R.string.action_reset),
            fontFamily = PlusJakartaFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 13.sp,
            color = textColor,
            maxLines = 1,
        )
    }
}

@Composable
private fun SpotifyOutlinedPillButton(
    label: String,
    icon: ImageVector,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val containerColor = if (enabled && isPressed) SpotifyDarkElevated else Color.Transparent
    val borderColor = if (enabled) SpotifyDarkTextPrimary.copy(alpha = 0.72f) else SpotifyDisabledTrack
    val contentColor = if (enabled) SpotifyDarkTextPrimary else SpotifyDisabledTrack

    Surface(
        onClick = onClick,
        enabled = enabled,
        interactionSource = interactionSource,
        modifier = modifier.height(48.dp),
        shape = CircleShape,
        color = containerColor,
        border = BorderStroke(width = 1.dp, color = borderColor),
        shadowElevation = 0.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(16.dp),
            )
            Spacer(modifier = Modifier.width(5.dp))
            Text(
                text = label,
                fontFamily = PlusJakartaFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 13.sp,
                color = contentColor,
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
