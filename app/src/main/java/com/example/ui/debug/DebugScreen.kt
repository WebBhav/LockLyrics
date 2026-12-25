package com.example.ui.debug

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BatteryChargingFull
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.lyrics.LyricsCatalog
import com.example.data.lyrics.LyricsResult
import com.example.data.lyrics.SongOffsetRepository
import com.example.data.model.NowPlaying
import com.example.domain.lyrics.CleanedTrackMetadata
import com.example.domain.sync.SyncState
import com.example.ui.theme.LocalExtendedColors
import com.example.ui.theme.SpotifyGreen
import com.example.ui.theme.SpotifyOnGreen
import com.example.ui.theme.SpotifyPrimaryButton
import com.example.ui.theme.SpotifySecondaryButton
import com.example.ui.theme.spotifyCardColors
import com.example.ui.theme.spotifyCardElevation
import com.example.ui.theme.spotifySliderColors
import com.example.service.LockScreenDiagnostics
import com.example.util.CrashLogger
import com.example.util.PermissionHelper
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
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.TopCenter,
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 680.dp)
                    .padding(innerPadding),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(24.dp),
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

                item(key = "lyrics_diagnostics") {
                    LyricsDiagnosticsCard(
                        nowPlaying = state.nowPlaying,
                        cleaned = state.cleanedMetadata,
                        syncState = state.syncState,
                        lyricsResult = state.lyricsResult,
                        cachedCount = state.cachedLyricsCount,
                        onOpenLiveLyrics = onOpenLiveLyrics,
                        onClearCache = { viewModel.clearLyricsCache() },
                        onRefetch = { viewModel.retryCurrentSongLyrics() },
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
                        autoStartEnabled = state.settings.lockScreenActivityEnabled,
                        serviceRunning = state.isForegroundServiceRunning,
                        notificationAccessGranted = state.permissions.notificationAccessGranted,
                        postNotificationsGranted = state.permissions.postNotificationsGranted,
                        notificationsAllowed = state.permissions.notificationsEnabled,
                        overlayGranted = state.permissions.overlayGranted,
                        batteryOptimizationExempt = state.permissions.batteryOptimizationExempt,
                        lastAutoStart = state.lastAutoStart,
                        notificationStatus = state.notificationStatus,
                        testCountdownSeconds = state.testCountdownSeconds,
                        onEnableAutoStart = {
                            viewModel.enableLockScreenAutoStart(context)
                        },
                        onStartService = {
                            viewModel.startForegroundServiceNow(context)
                        },
                        onGrantNotificationAccess = {
                            PermissionHelper.openNotificationListenerSettings(context)
                        },
                        onGrantPostNotifications = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                !state.permissions.postNotificationsGranted
                            ) {
                                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                PermissionHelper.openAppNotificationSettings(context)
                            }
                        },
                        onGrantOverlay = {
                            PermissionHelper.openOverlaySettings(context)
                        },
                        onGrantBatteryExemption = {
                            PermissionHelper.openBatteryOptimizationSettings(context)
                        },
                        onCopyDiagnostics = {
                            runCatching {
                                val clipboard = context.getSystemService(ClipboardManager::class.java)
                                val report = LockScreenDiagnostics.buildCopyReport(
                                    lastAutoStartText = state.lastAutoStart,
                                    notificationStatusText = state.notificationStatus,
                                )
                                clipboard?.setPrimaryClip(
                                    ClipData.newPlainText("LockLyrics Lock-Screen Diagnostics", report)
                                )
                            }
                        },
                        onTestLockScreenStart = {
                            viewModel.testLockScreenAutoStart(context)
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

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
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
                    shape = CircleShape,
                    color = SpotifyGreen,
                ) {
                    Box(
                        modifier = Modifier.size(44.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.GraphicEq,
                            contentDescription = null,
                            tint = SpotifyOnGreen,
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
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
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
            shape = CircleShape,
            color = badgeColor.copy(alpha = 0.16f),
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
    autoStartEnabled: Boolean,
    serviceRunning: Boolean,
    notificationAccessGranted: Boolean,
    postNotificationsGranted: Boolean,
    notificationsAllowed: Boolean,
    overlayGranted: Boolean,
    batteryOptimizationExempt: Boolean,
    lastAutoStart: String,
    notificationStatus: String,
    testCountdownSeconds: Int,
    onEnableAutoStart: () -> Unit,
    onStartService: () -> Unit,
    onGrantNotificationAccess: () -> Unit,
    onGrantPostNotifications: () -> Unit,
    onGrantOverlay: () -> Unit,
    onGrantBatteryExemption: () -> Unit,
    onCopyDiagnostics: () -> Unit,
    onTestLockScreenStart: () -> Unit,
) {
    val extendedColors = LocalExtendedColors.current
    var copiedDiagnostics by remember(lastAutoStart, notificationStatus) { mutableStateOf(false) }

    val lockScreenIsDefault = autoStartEnabled &&
        serviceRunning &&
        notificationsAllowed &&
        overlayGranted &&
        batteryOptimizationExempt
    val defaultStatusColor = if (lockScreenIsDefault) {
        extendedColors.statusGranted
    } else {
        extendedColors.statusPending
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("setup_status_card"),
        shape = RoundedCornerShape(8.dp),
        colors = spotifyCardColors(),
        elevation = spotifyCardElevation(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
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

            // Combined "Lock screen is default" row (green ONLY when all 5 checks pass)
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = defaultStatusColor.copy(alpha = 0.12f),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("lockscreen_default_row"),
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = if (lockScreenIsDefault) {
                                Icons.Rounded.CheckCircle
                            } else {
                                Icons.Rounded.WarningAmber
                            },
                            contentDescription = stringResource(R.string.cd_permission_status),
                            tint = defaultStatusColor,
                            modifier = Modifier.size(20.dp),
                        )
                        Text(
                            text = stringResource(R.string.setup_default_lockscreen_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = defaultStatusColor,
                        )
                    }

                    Text(
                        text = stringResource(
                            if (lockScreenIsDefault) {
                                R.string.setup_default_lockscreen_ready
                            } else {
                                R.string.setup_default_lockscreen_pending
                            }
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    if (!autoStartEnabled) {
                        SetupFixRow(
                            label = stringResource(R.string.setup_fix_auto_start),
                            actionLabel = stringResource(R.string.setup_fix_auto_start_action),
                            tag = "fix_auto_start_button",
                            onClick = onEnableAutoStart,
                        )
                    }
                    if (!serviceRunning) {
                        SetupFixRow(
                            label = stringResource(R.string.setup_fix_service),
                            actionLabel = stringResource(R.string.setup_fix_service_action),
                            tag = "fix_service_button",
                            onClick = onStartService,
                        )
                    }
                    if (!notificationsAllowed) {
                        SetupFixRow(
                            label = stringResource(R.string.setup_fix_notifications),
                            actionLabel = stringResource(R.string.setup_fix_notifications_action),
                            tag = "fix_notifications_button",
                            onClick = onGrantPostNotifications,
                        )
                    }
                    if (!overlayGranted) {
                        SetupFixRow(
                            label = stringResource(R.string.setup_fix_overlay),
                            actionLabel = stringResource(R.string.setup_fix_overlay_action),
                            tag = "fix_overlay_button",
                            onClick = onGrantOverlay,
                        )
                    }
                    if (!batteryOptimizationExempt) {
                        SetupFixRow(
                            label = stringResource(R.string.setup_fix_battery),
                            actionLabel = stringResource(R.string.setup_fix_battery_action),
                            tag = "fix_battery_button",
                            onClick = onGrantBatteryExemption,
                        )
                    }
                }
            }

            // Diagnostics lines + Copy + 5 s Test lock-screen start button
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = extendedColors.elevatedSurface,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("lockscreen_diagnostics_box"),
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = stringResource(R.string.setup_last_auto_start_line, lastAutoStart),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.testTag("last_auto_start_text"),
                    )
                    Text(
                        text = stringResource(R.string.setup_lyric_notification_line, notificationStatus),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.testTag("lyric_notification_status_text"),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SpotifySecondaryButton(
                            onClick = {
                                onCopyDiagnostics()
                                copiedDiagnostics = true
                            },
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                            modifier = Modifier.testTag("copy_lockscreen_diagnostics_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ContentCopy,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(
                                    if (copiedDiagnostics) R.string.action_copied else R.string.action_copy
                                ),
                                style = MaterialTheme.typography.labelLarge,
                            )
                        }

                        SpotifyPrimaryButton(
                            onClick = onTestLockScreenStart,
                            enabled = testCountdownSeconds == 0,
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("test_lockscreen_start_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Lock,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (testCountdownSeconds > 0) {
                                    stringResource(R.string.setup_test_lockscreen_countdown, testCountdownSeconds)
                                } else {
                                    stringResource(R.string.setup_test_lockscreen_button)
                                },
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            HorizontalDivider(color = extendedColors.divider)

            PermissionRow(
                icon = Icons.Rounded.Headphones,
                title = stringResource(R.string.perm_notification_access_title),
                description = stringResource(R.string.perm_notification_access_desc),
                granted = notificationAccessGranted,
                buttonTag = "grant_notification_access_button",
                onAction = onGrantNotificationAccess,
            )

            HorizontalDivider(color = extendedColors.divider)

            PermissionRow(
                icon = Icons.Outlined.NotificationsActive,
                title = stringResource(R.string.perm_post_notifications_title),
                description = stringResource(R.string.perm_post_notifications_desc),
                granted = postNotificationsGranted && notificationsAllowed,
                buttonTag = "grant_post_notifications_button",
                onAction = onGrantPostNotifications,
            )

            HorizontalDivider(color = extendedColors.divider)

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
private fun SetupFixRow(
    label: String,
    actionLabel: String,
    tag: String,
    onClick: () -> Unit,
) {
    val extendedColors = LocalExtendedColors.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = extendedColors.statusPending,
            modifier = Modifier
                .weight(1f)
                .padding(end = 8.dp),
        )
        SpotifySecondaryButton(
            onClick = onClick,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            modifier = Modifier.testTag(tag),
        ) {
            Text(
                text = actionLabel,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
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
                shape = RoundedCornerShape(8.dp),
                color = extendedColors.elevatedSurface,
            ) {
                Box(
                    modifier = Modifier.size(40.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = statusColor,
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
                        modifier = Modifier.size(18.dp),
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
                SpotifySecondaryButton(
                    onClick = onAction,
                    modifier = Modifier.testTag(buttonTag),
                ) {
                    Text(
                        text = stringResource(R.string.action_open_settings),
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            } else {
                SpotifyPrimaryButton(
                    onClick = onAction,
                    modifier = Modifier.testTag(buttonTag),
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
    val extendedColors = LocalExtendedColors.current

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("oem_reliability_card"),
        shape = RoundedCornerShape(8.dp),
        colors = spotifyCardColors(),
        elevation = spotifyCardElevation(),
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Icon(
                imageVector = Icons.Outlined.Info,
                contentDescription = stringResource(R.string.cd_oem_tip),
                tint = extendedColors.statusPending,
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
    nowPlaying: NowPlaying,
    cleaned: CleanedTrackMetadata?,
    syncState: SyncState,
    lyricsResult: LyricsResult,
    cachedCount: Int,
    onOpenLiveLyrics: () -> Unit,
    onClearCache: () -> Unit,
    onRefetch: () -> Unit,
) {
    val extendedColors = LocalExtendedColors.current
    val uriHandler = LocalUriHandler.current

    val rawSourceName = when (lyricsResult) {
        is LyricsResult.Synced -> lyricsResult.sourceName
        is LyricsResult.Plain -> lyricsResult.sourceName
        is LyricsResult.NotFound -> lyricsResult.sourceName
        else -> ""
    }
    val sourceDisplay: String? = when (lyricsResult) {
        is LyricsResult.Synced -> formatLyricsSourceLabel(
            fromCache = lyricsResult.fromCache,
            sourceName = lyricsResult.sourceName,
        )
        is LyricsResult.Plain -> formatLyricsSourceLabel(
            fromCache = lyricsResult.fromCache,
            sourceName = lyricsResult.sourceName,
        )
        is LyricsResult.NotFound -> formatLyricsSourceLabel(
            fromCache = lyricsResult.fromCache,
            sourceName = lyricsResult.sourceName,
        )
        else -> null
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("lyrics_diagnostics_card"),
        shape = RoundedCornerShape(8.dp),
        colors = spotifyCardColors(),
        elevation = spotifyCardElevation(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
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
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Lyrics,
                        contentDescription = null,
                        tint = extendedColors.greenTextOrIcon,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = stringResource(R.string.section_lyrics_diagnostics),
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }

                if (sourceDisplay != null) {
                    Surface(
                        shape = CircleShape,
                        color = extendedColors.statusGranted.copy(alpha = 0.16f),
                        modifier = Modifier.testTag("lyrics_source_badge"),
                    ) {
                        Text(
                            text = sourceDisplay,
                            style = MaterialTheme.typography.labelSmall,
                            color = extendedColors.statusGranted,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                }
            }

            val sourceCredit = LyricsCatalog.attributionForSourceName(rawSourceName)
            if (sourceCredit != null && (lyricsResult is LyricsResult.Synced || lyricsResult is LyricsResult.Plain)) {
                val (label, url) = sourceCredit
                Text(
                    text = stringResource(R.string.settings_source_credit_link, label, url),
                    style = MaterialTheme.typography.bodySmall.copy(
                        textDecoration = TextDecoration.Underline,
                    ),
                    color = extendedColors.greenTextOrIcon,
                    modifier = Modifier
                        .clickable { runCatching { uriHandler.openUri(url) } }
                        .padding(vertical = 4.dp)
                        .testTag("lyrics_source_attribution_link"),
                )
            }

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
                            color = SpotifyGreen,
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
                        shape = RoundedCornerShape(8.dp),
                        color = extendedColors.elevatedSurface,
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
                                color = extendedColors.greenTextOrIcon,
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
                        color = extendedColors.statusPending,
                        modifier = Modifier.testTag("lyrics_status_text"),
                    )
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = extendedColors.elevatedSurface,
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
                        color = extendedColors.error,
                        modifier = Modifier.testTag("lyrics_status_text"),
                    )
                }
            }

            val helperParts = buildList {
                if (nowPlaying.title.isNotBlank()) add(nowPlaying.title)
                if (nowPlaying.artist.isNotBlank()) add(nowPlaying.artist)
                if (sourceDisplay != null) {
                    add(stringResource(R.string.lyrics_preview_source_prefix, sourceDisplay))
                }
            }
            if (helperParts.isNotEmpty()) {
                Text(
                    text = helperParts.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("lyrics_preview_helper_line"),
                )
            }

            HorizontalDivider(color = extendedColors.divider)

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

            SpotifyPrimaryButton(
                onClick = onOpenLiveLyrics,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("open_live_lyrics_button"),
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
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SpotifySecondaryButton(
                    onClick = onRefetch,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("refetch_lyrics_button"),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.action_retry_lyrics),
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                SpotifySecondaryButton(
                    onClick = onClearCache,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("clear_cache_button"),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.action_clear_cache),
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun formatLyricsSourceLabel(
    fromCache: Boolean,
    sourceName: String,
): String {
    return when {
        fromCache && sourceName.isNotBlank() ->
            stringResource(R.string.lyrics_source_cache_with_provider, sourceName)
        fromCache ->
            stringResource(R.string.lyrics_source_cache)
        sourceName.isNotBlank() ->
            sourceName
        else ->
            stringResource(R.string.lyrics_source_network)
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
    val extendedColors = LocalExtendedColors.current

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("sync_offset_card"),
        shape = RoundedCornerShape(8.dp),
        colors = spotifyCardColors(),
        elevation = spotifyCardElevation(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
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
                        tint = extendedColors.greenTextOrIcon,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = stringResource(R.string.section_sync_offset),
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }

                val formatted = if (offsetMs > 0) "+$offsetMs ms" else "$offsetMs ms"
                Text(
                    text = formatted,
                    style = MaterialTheme.typography.labelMedium,
                    color = extendedColors.greenTextOrIcon,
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
                    extendedColors.greenTextOrIcon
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
                colors = spotifySliderColors(),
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
                SpotifySecondaryButton(
                    onClick = onReset,
                    enabled = hasActiveSong && offsetMs != 0,
                    modifier = Modifier.testTag("sync_offset_reset_button"),
                ) {
                    Text(
                        text = stringResource(R.string.action_reset),
                        style = MaterialTheme.typography.labelLarge,
                    )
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
    val extendedColors = LocalExtendedColors.current
    var copied by remember(crashTrace) { mutableStateOf(false) }
    val verticalScroll = rememberScrollState()
    val horizontalScroll = rememberScrollState()

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("crash_report_card"),
        shape = RoundedCornerShape(8.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
        elevation = spotifyCardElevation(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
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
                    tint = extendedColors.error,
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
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.background,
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
                SpotifyPrimaryButton(
                    onClick = {
                        onCopy()
                        copied = true
                    },
                    modifier = Modifier
                        .weight(1f)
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

                SpotifySecondaryButton(
                    onClick = onClear,
                    modifier = Modifier.testTag("clear_crash_log_button"),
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
