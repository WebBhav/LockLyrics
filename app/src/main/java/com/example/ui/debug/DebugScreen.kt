package com.example.ui.debug

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BatteryChargingFull
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PauseCircle
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.lyrics.LyricsResult
import com.example.data.lyrics.SongOffsetRepository
import com.example.data.model.NowPlaying
import com.example.domain.lyrics.CleanedTrackMetadata
import com.example.domain.sync.SyncState
import com.example.ui.theme.LocalExtendedColors
import com.example.util.CrashLogger
import com.example.util.PermissionHelper
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun DebugScreen(
    viewModel: DebugViewModel,
    onOpenLiveLyrics: () -> Unit,
    modifier: Modifier = Modifier,
    applyBottomNavPadding: Boolean = false,
) {
    val context = LocalContext.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var lastCrashTrace by remember { mutableStateOf(CrashLogger.readLastCrash(context)) }
    var hasPromptedNotificationPermission by rememberSaveable { mutableStateOf(false) }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.refreshPermissions(context)
        lastCrashTrace = CrashLogger.readLastCrash(context)
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) {
        viewModel.refreshPermissions(context)
    }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !hasPromptedNotificationPermission &&
            !PermissionHelper.isPostNotificationsGranted(context)
        ) {
            hasPromptedNotificationPermission = true
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    val primaryGlow = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
    val secondaryGlow = MaterialTheme.colorScheme.secondary.copy(alpha = 0.10f)

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = if (applyBottomNavPadding) {
            WindowInsets.statusBars
        } else {
            WindowInsets.safeDrawing
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .drawBehind {
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(primaryGlow, Color.Transparent),
                            center = Offset(size.width * 0.15f, size.height * 0.08f),
                            radius = size.width * 0.75f,
                        ),
                        center = Offset(size.width * 0.15f, size.height * 0.08f),
                        radius = size.width * 0.75f,
                    )
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(secondaryGlow, Color.Transparent),
                            center = Offset(size.width * 0.92f, size.height * 0.25f),
                            radius = size.width * 0.6f,
                        ),
                        center = Offset(size.width * 0.92f, size.height * 0.25f),
                        radius = size.width * 0.6f,
                    )
                },
            contentAlignment = Alignment.TopCenter,
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 680.dp)
                    .padding(innerPadding),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                item(key = "header") {
                    HeaderSection(
                        isListenerConnected = state.isListenerConnected,
                        onRefresh = { viewModel.refreshPermissions(context) },
                    )
                }

                if (!lastCrashTrace.isNullOrBlank()) {
                    item(key = "crash_report") {
                        CrashReportCard(
                            crashTrace = lastCrashTrace.orEmpty(),
                            onCopy = {
                                val clipboard = context.getSystemService(ClipboardManager::class.java)
                                clipboard?.setPrimaryClip(
                                    ClipData.newPlainText("LockLyrics Crash Log", lastCrashTrace.orEmpty())
                                )
                            },
                            onClear = {
                                CrashLogger.clearLastCrash(context)
                                lastCrashTrace = null
                            },
                        )
                    }
                }

                item(key = "now_playing") {
                    NowPlayingDebugCard(
                        nowPlaying = state.nowPlaying,
                        livePositionMs = state.livePositionMs,
                        allowedCount = state.settings.allowedPackages.size,
                    )
                }

                item(key = "lyrics_diagnostics") {
                    LyricsDiagnosticsCard(
                        cleaned = state.cleanedMetadata,
                        syncState = state.syncState,
                        lyricsResult = state.lyricsResult,
                        cachedCount = state.cachedLyricsCount,
                        onOpenLiveLyrics = onOpenLiveLyrics,
                        onClearCache = { viewModel.clearLyricsCache() },
                        onRefetch = { viewModel.refetchLyrics() },
                    )
                }

                item(key = "lockscreen_notif") {
                    LockScreenNotificationCard(
                        ongoingNotificationEnabled = state.settings.ongoingNotificationEnabled,
                        isServiceRunning = state.isForegroundServiceRunning,
                        hasActiveTrack = state.nowPlaying.hasTrack,
                        onToggleEnabled = { enabled ->
                            viewModel.setOngoingNotificationEnabled(context, enabled)
                        },
                        onToggleServiceNow = {
                            viewModel.toggleForegroundService(context)
                        },
                    )
                }

                item(key = "sync_offset") {
                    SyncOffsetCard(
                        hasActiveSong = state.syncState.songKey.isNotBlank(),
                        songLabel = listOf(state.nowPlaying.title, state.nowPlaying.artist)
                            .filter { it.isNotBlank() }
                            .joinToString(" · "),
                        offsetMs = state.syncState.offsetMs,
                        onOffsetChange = { viewModel.setCurrentSongOffsetMs(it) },
                        onReset = { viewModel.resetCurrentSongOffsetMs() },
                    )
                }

                item(key = "setup") {
                    SetupStatusCard(
                        notificationAccessGranted = state.permissions.notificationAccessGranted,
                        postNotificationsGranted = state.permissions.postNotificationsGranted,
                        fullScreenIntentAllowed = state.permissions.fullScreenIntentAllowed,
                        batteryOptimizationExempt = state.permissions.batteryOptimizationExempt,
                        onGrantNotificationAccess = {
                            PermissionHelper.openNotificationListenerSettings(context)
                        },
                        onGrantPostNotifications = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                PermissionHelper.openAppNotificationSettings(context)
                            }
                        },
                        onGrantFullScreenIntent = {
                            PermissionHelper.openFullScreenIntentSettings(context)
                        },
                        onGrantBatteryExemption = {
                            PermissionHelper.openBatteryOptimizationSettings(context)
                        },
                    )
                }

                item(key = "oem_tip") {
                    OemReliabilityNoteCard()
                }
            }
        }
    }
}

@Composable
private fun HeaderSection(
    isListenerConnected: Boolean,
    onRefresh: () -> Unit,
) {
    val extendedColors = LocalExtendedColors.current
    val badgeColor by animateColorAsState(
        targetValue = if (isListenerConnected) {
            extendedColors.statusGranted
        } else {
            extendedColors.statusPending
        },
        label = "listenerBadgeColor",
    )

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                ) {
                    Box(
                        modifier = Modifier.size(44.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.GraphicEq,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                }
                Column {
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Text(
                        text = stringResource(R.string.phase_badge),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }

            IconButton(
                onClick = onRefresh,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("refresh_status_button"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = stringResource(R.string.cd_refresh_status),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Surface(
            shape = RoundedCornerShape(999.dp),
            color = badgeColor.copy(alpha = 0.14f),
            border = BorderStroke(1.dp, badgeColor.copy(alpha = 0.35f)),
            modifier = Modifier.testTag("listener_status_pill"),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(badgeColor),
                )
                Text(
                    text = if (isListenerConnected) {
                        stringResource(R.string.listener_connected)
                    } else {
                        stringResource(R.string.listener_disconnected)
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = badgeColor,
                )
            }
        }
    }
}

@Composable
private fun NowPlayingDebugCard(
    nowPlaying: NowPlaying,
    livePositionMs: Long,
    allowedCount: Int,
) {
    val infiniteTransition = rememberInfiniteTransition(label = "playingPulse")
    val pulseAlpha by infiniteTransition.animateFloat(
        initialValue = 0.45f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 850),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "pulseAlpha",
    )

    val albumBitmap = remember(nowPlaying.albumArt) {
        nowPlaying.albumArt?.asImageBitmap()
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("now_playing_debug_card"),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
        ),
        border = BorderStroke(
            width = 1.dp,
            color = if (nowPlaying.isPlaying) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
            } else {
                MaterialTheme.colorScheme.outlineVariant
            },
        ),
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.section_now_playing_debug),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                PlaybackStateBadge(
                    isPlaying = nowPlaying.isPlaying,
                    hasTrack = nowPlaying.hasTrack,
                    pulseAlpha = pulseAlpha,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(84.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                ) {
                    if (albumBitmap != null) {
                        Image(
                            bitmap = albumBitmap,
                            contentDescription = stringResource(R.string.cd_album_art),
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Image(
                            painter = painterResource(id = R.drawable.img_album_placeholder_1796494502061),
                            contentDescription = stringResource(R.string.cd_album_art),
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (nowPlaying.hasTrack) {
                        Text(
                            text = nowPlaying.title,
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("debug_track_title"),
                        )
                        Text(
                            text = nowPlaying.artist.ifBlank { stringResource(R.string.unknown_artist) },
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("debug_track_artist"),
                        )
                        if (nowPlaying.album.isNotBlank()) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Album,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(14.dp),
                                )
                                Text(
                                    text = nowPlaying.album,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    } else {
                        Text(
                            text = stringResource(R.string.empty_media_title),
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = stringResource(R.string.empty_media_subtitle),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            // Live progress bar
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val progress = if (nowPlaying.durationMs > 0L) {
                    (livePositionMs.toFloat() / nowPlaying.durationMs.toFloat()).coerceIn(0f, 1f)
                } else {
                    0f
                }
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(999.dp)),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = formatDurationMs(livePositionMs),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.testTag("debug_live_position_text"),
                    )
                    Text(
                        text = formatDurationMs(nowPlaying.durationMs),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag("debug_duration_text"),
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // Monospace telemetry rows
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TelemetryRow(
                    label = stringResource(R.string.debug_label_package),
                    value = nowPlaying.packageName.ifBlank { "—" },
                    valueTag = "debug_package_value",
                )
                TelemetryRow(
                    label = stringResource(R.string.debug_label_raw_position),
                    value = "${nowPlaying.positionMs} ms",
                )
                TelemetryRow(
                    label = stringResource(R.string.debug_label_live_position),
                    value = "$livePositionMs ms",
                )
                TelemetryRow(
                    label = stringResource(R.string.debug_label_duration),
                    value = "${nowPlaying.durationMs} ms",
                )
                TelemetryRow(
                    label = stringResource(R.string.debug_label_speed),
                    value = String.format(Locale.US, "%.2fx", nowPlaying.playbackSpeed),
                )
                TelemetryRow(
                    label = stringResource(R.string.debug_label_allowlist),
                    value = if (allowedCount == 0) {
                        stringResource(R.string.debug_allowlist_all)
                    } else {
                        stringResource(R.string.debug_allowlist_count, allowedCount)
                    },
                )
            }
        }
    }
}

@Composable
private fun PlaybackStateBadge(
    isPlaying: Boolean,
    hasTrack: Boolean,
    pulseAlpha: Float,
) {
    val extendedColors = LocalExtendedColors.current
    val (label, color, icon) = when {
        isPlaying -> Triple(
            stringResource(R.string.state_playing),
            extendedColors.statusGranted,
            Icons.Rounded.PlayCircle,
        )
        hasTrack -> Triple(
            stringResource(R.string.state_paused),
            MaterialTheme.colorScheme.secondary,
            Icons.Rounded.PauseCircle,
        )
        else -> Triple(
            stringResource(R.string.state_idle),
            MaterialTheme.colorScheme.onSurfaceVariant,
            Icons.Rounded.MusicNote,
        )
    }

    Surface(
        shape = RoundedCornerShape(999.dp),
        color = color.copy(alpha = 0.14f),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = color.copy(alpha = if (isPlaying) pulseAlpha else 1f),
                modifier = Modifier.size(14.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = color,
            )
        }
    }
}

@Composable
private fun TelemetryRow(
    label: String,
    value: String,
    valueTag: String? = null,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = if (valueTag != null) Modifier.testTag(valueTag) else Modifier,
        )
    }
}

@Composable
private fun SetupStatusCard(
    notificationAccessGranted: Boolean,
    postNotificationsGranted: Boolean,
    fullScreenIntentAllowed: Boolean,
    batteryOptimizationExempt: Boolean,
    onGrantNotificationAccess: () -> Unit,
    onGrantPostNotifications: () -> Unit,
    onGrantFullScreenIntent: () -> Unit,
    onGrantBatteryExemption: () -> Unit,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("setup_status_card"),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = stringResource(R.string.section_setup_status),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = stringResource(R.string.section_setup_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            PermissionRow(
                icon = Icons.Rounded.Headphones,
                title = stringResource(R.string.perm_notification_access_title),
                description = stringResource(R.string.perm_notification_access_desc),
                granted = notificationAccessGranted,
                buttonTag = "grant_notification_access_button",
                onAction = onGrantNotificationAccess,
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            PermissionRow(
                icon = Icons.Outlined.NotificationsActive,
                title = stringResource(R.string.perm_post_notifications_title),
                description = stringResource(R.string.perm_post_notifications_desc),
                granted = postNotificationsGranted,
                buttonTag = "grant_post_notifications_button",
                onAction = onGrantPostNotifications,
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            PermissionRow(
                icon = Icons.Outlined.Fullscreen,
                title = stringResource(R.string.perm_full_screen_intent_title),
                description = stringResource(R.string.perm_full_screen_intent_desc),
                granted = fullScreenIntentAllowed,
                buttonTag = "grant_full_screen_intent_button",
                onAction = onGrantFullScreenIntent,
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            PermissionRow(
                icon = Icons.Outlined.BatteryChargingFull,
                title = stringResource(R.string.perm_battery_title),
                description = stringResource(R.string.perm_battery_desc),
                granted = batteryOptimizationExempt,
                buttonTag = "grant_battery_exemption_button",
                onAction = onGrantBatteryExemption,
            )
        }
    }
}

@Composable
private fun PermissionRow(
    icon: ImageVector,
    title: String,
    description: String,
    granted: Boolean,
    buttonTag: String,
    onAction: () -> Unit,
) {
    val extendedColors = LocalExtendedColors.current
    val statusColor = if (granted) extendedColors.statusGranted else extendedColors.statusPending

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
                Box(
                    modifier = Modifier.size(40.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = if (granted) statusColor else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Icon(
                        imageVector = if (granted) {
                            Icons.Rounded.CheckCircle
                        } else {
                            Icons.Rounded.WarningAmber
                        },
                        contentDescription = stringResource(R.string.cd_permission_status),
                        tint = statusColor,
                        modifier = Modifier.size(16.dp),
                    )
                }
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = if (granted) {
                    stringResource(R.string.status_granted)
                } else {
                    stringResource(R.string.status_required)
                },
                style = MaterialTheme.typography.labelMedium,
                color = statusColor,
            )

            if (granted) {
                OutlinedButton(
                    onClick = onAction,
                    modifier = Modifier
                        .height(48.dp)
                        .testTag(buttonTag),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                ) {
                    Text(
                        text = stringResource(R.string.action_open_settings),
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            } else {
                FilledTonalButton(
                    onClick = onAction,
                    modifier = Modifier
                        .height(48.dp)
                        .testTag(buttonTag),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    ),
                ) {
                    Text(
                        text = stringResource(R.string.action_grant),
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }
        }
    }
}

@Composable
private fun OemReliabilityNoteCard() {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("oem_reliability_card"),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.35f)),
    ) {
        Row(
            modifier = Modifier.padding(18.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Icon(
                imageVector = Icons.Outlined.Info,
                contentDescription = stringResource(R.string.cd_oem_tip),
                tint = MaterialTheme.colorScheme.tertiary,
                modifier = Modifier
                    .padding(top = 2.dp)
                    .size(20.dp),
            )
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = stringResource(R.string.oem_note_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = stringResource(R.string.oem_note_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun LyricsDiagnosticsCard(
    cleaned: CleanedTrackMetadata?,
    syncState: SyncState,
    lyricsResult: LyricsResult,
    cachedCount: Int,
    onOpenLiveLyrics: () -> Unit,
    onClearCache: () -> Unit,
    onRefetch: () -> Unit,
) {
    val extendedColors = LocalExtendedColors.current

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("lyrics_diagnostics_card"),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Lyrics,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = stringResource(R.string.section_lyrics_diagnostics),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                val fromCache = when (lyricsResult) {
                    is LyricsResult.Synced -> lyricsResult.fromCache
                    is LyricsResult.Plain -> lyricsResult.fromCache
                    is LyricsResult.NotFound -> lyricsResult.fromCache
                    else -> null
                }
                if (fromCache != null) {
                    val chipColor = if (fromCache) {
                        extendedColors.statusGranted
                    } else {
                        MaterialTheme.colorScheme.primary
                    }
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = chipColor.copy(alpha = 0.14f),
                    ) {
                        Text(
                            text = if (fromCache) {
                                stringResource(R.string.lyrics_source_cache)
                            } else {
                                stringResource(R.string.lyrics_source_network)
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = chipColor,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                }
            }

            // Status summary
            when (lyricsResult) {
                LyricsResult.Idle -> {
                    Text(
                        text = stringResource(R.string.lyrics_status_idle),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                LyricsResult.Loading -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = stringResource(R.string.lyrics_status_loading),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
                is LyricsResult.Synced -> {
                    Text(
                        text = stringResource(R.string.lyrics_status_synced, lyricsResult.lines.size),
                        style = MaterialTheme.typography.titleMedium,
                        color = extendedColors.statusGranted,
                        modifier = Modifier.testTag("lyrics_status_text"),
                    )
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            val currentText = syncState.currentLine?.text
                                ?: lyricsResult.lines.firstOrNull()?.text
                                ?: ""
                            val nextText = syncState.nextLine?.text
                                ?: lyricsResult.lines.getOrNull(1)?.text
                                ?: ""
                            Text(
                                text = currentText,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.testTag("debug_live_lyric_current"),
                            )
                            if (nextText.isNotBlank()) {
                                Text(
                                    text = nextText,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
                is LyricsResult.Plain -> {
                    Text(
                        text = stringResource(R.string.lyrics_status_plain, lyricsResult.lines.size),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.testTag("lyrics_status_text"),
                    )
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            lyricsResult.lines.take(4).forEach { line ->
                                Text(
                                    text = line,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
                is LyricsResult.NotFound -> {
                    Text(
                        text = if (lyricsResult.instrumental) {
                            stringResource(R.string.lyrics_status_instrumental)
                        } else {
                            stringResource(R.string.lyrics_status_not_found)
                        },
                        style = MaterialTheme.typography.titleMedium,
                        color = extendedColors.statusPending,
                        modifier = Modifier.testTag("lyrics_status_text"),
                    )
                }
                is LyricsResult.Error -> {
                    Text(
                        text = stringResource(R.string.lyrics_status_error, lyricsResult.message),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.testTag("lyrics_status_text"),
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            if (cleaned != null) {
                TelemetryRow(
                    label = stringResource(R.string.lyrics_label_cleaned_query),
                    value = "${cleaned.title} · ${cleaned.artist.ifBlank { "—" }}",
                )
            }
            TelemetryRow(
                label = stringResource(R.string.lyrics_label_cache_entries),
                value = cachedCount.toString(),
                valueTag = "lyrics_cache_count_value",
            )

            FilledTonalButton(
                onClick = onOpenLiveLyrics,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("open_live_lyrics_button"),
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                ),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Lyrics,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.action_open_live_lyrics),
                    style = MaterialTheme.typography.labelLarge,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(
                    onClick = onRefetch,
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("refetch_lyrics_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(text = stringResource(R.string.action_refetch))
                }
                Spacer(modifier = Modifier.width(8.dp))
                OutlinedButton(
                    onClick = onClearCache,
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("clear_cache_button"),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(text = stringResource(R.string.action_clear_cache))
                }
            }
        }
    }
}

@Composable
private fun SyncOffsetCard(
    hasActiveSong: Boolean,
    songLabel: String,
    offsetMs: Int,
    onOffsetChange: (Int) -> Unit,
    onReset: () -> Unit,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("sync_offset_card"),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Tune,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = stringResource(R.string.section_sync_offset),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }

                val formatted = if (offsetMs > 0) "+$offsetMs ms" else "$offsetMs ms"
                Text(
                    text = formatted,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.testTag("sync_offset_value"),
                )
            }

            Text(
                text = if (hasActiveSong) {
                    stringResource(R.string.sync_offset_active_track, songLabel)
                } else {
                    stringResource(R.string.sync_offset_no_track)
                },
                style = MaterialTheme.typography.labelMedium,
                color = if (hasActiveSong) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            Text(
                text = stringResource(R.string.sync_offset_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Slider(
                value = offsetMs.toFloat(),
                enabled = hasActiveSong,
                onValueChange = { raw ->
                    val step = SongOffsetRepository.STEP_MS
                    val snapped = ((raw / step).roundToInt() * step).coerceIn(
                        SongOffsetRepository.MIN_OFFSET_MS,
                        SongOffsetRepository.MAX_OFFSET_MS,
                    )
                    onOffsetChange(snapped)
                },
                valueRange = SongOffsetRepository.MIN_OFFSET_MS.toFloat()..SongOffsetRepository.MAX_OFFSET_MS.toFloat(),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("sync_offset_slider"),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "-5000 ms",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(
                    onClick = onReset,
                    enabled = hasActiveSong && offsetMs != 0,
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("sync_offset_reset_button"),
                ) {
                    Text(text = stringResource(R.string.action_reset))
                }
                Text(
                    text = "+5000 ms",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun CrashReportCard(
    crashTrace: String,
    onCopy: () -> Unit,
    onClear: () -> Unit,
) {
    var copied by remember(crashTrace) { mutableStateOf(false) }
    val verticalScroll = rememberScrollState()
    val horizontalScroll = rememberScrollState()

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("crash_report_card"),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.28f),
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.55f)),
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.ErrorOutline,
                    contentDescription = stringResource(R.string.cd_crash_report),
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(22.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.crash_report_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = stringResource(R.string.crash_report_subtitle),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 120.dp, max = 260.dp)
                    .testTag("crash_report_scroll_box"),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(verticalScroll)
                        .horizontalScroll(horizontalScroll)
                        .padding(12.dp),
                ) {
                    Text(
                        text = crashTrace,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.testTag("crash_report_text"),
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilledTonalButton(
                    onClick = {
                        onCopy()
                        copied = true
                    },
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("copy_crash_log_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(
                            if (copied) R.string.action_copied else R.string.action_copy
                        ),
                        style = MaterialTheme.typography.labelLarge,
                    )
                }

                OutlinedButton(
                    onClick = onClear,
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("clear_crash_log_button"),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                ) {
                    Text(
                        text = stringResource(R.string.action_clear),
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }
        }
    }
}

private fun formatDurationMs(durationMs: Long): String {
    val totalSeconds = (durationMs / 1000L).coerceAtLeast(0L)
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    return String.format(Locale.US, "%d:%02d", minutes, seconds)
}
