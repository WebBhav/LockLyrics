package com.example.ui.settings

import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BatteryChargingFull
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FormatSize
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.lyrics.SongOffsetRepository
import com.example.data.settings.AppSettings
import com.example.data.settings.LyricsStyle
import com.example.data.settings.ThemeMode
import com.example.domain.lyrics.PunctuationMode
import com.example.ui.lockscreen.LockScreenLyricsActivity
import com.example.ui.theme.LocalExtendedColors
import com.example.ui.theme.OutfitFontFamily
import com.example.util.PermissionHelper
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    modifier: Modifier = Modifier,
    applyBottomNavPadding: Boolean = false,
) {
    val context = LocalContext.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val extendedColors = LocalExtendedColors.current

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.refreshPermissionsAndApps(context)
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
                    .padding(innerPadding)
                    .testTag("settings_list"),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                item(key = "settings_header") {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = stringResource(R.string.nav_settings),
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                        Text(
                            text = stringResource(R.string.settings_subtitle),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                // 1. Lock-screen display modes
                item(key = "lockscreen_modes") {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_lockscreen_card"),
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
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Lock,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp),
                                )
                                Text(
                                    text = stringResource(R.string.settings_section_lockscreen),
                                    style = MaterialTheme.typography.titleLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }

                            // Mode A: Full-screen lock-screen activity
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(end = 12.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(
                                        text = stringResource(R.string.settings_mode_fullscreen_title),
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    Text(
                                        text = stringResource(R.string.settings_mode_fullscreen_desc),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Switch(
                                    checked = state.settings.lockScreenActivityEnabled,
                                    onCheckedChange = { enabled ->
                                        viewModel.setLockScreenActivityEnabled(context, enabled)
                                    },
                                    modifier = Modifier.testTag("settings_fullscreen_switch"),
                                )
                            }

                            if (state.settings.lockScreenActivityEnabled && !state.permissions.fullScreenIntentAllowed) {
                                Surface(
                                    shape = MaterialTheme.shapes.medium,
                                    color = extendedColors.statusPending.copy(alpha = 0.14f),
                                    border = BorderStroke(1.dp, extendedColors.statusPending.copy(alpha = 0.35f)),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Row(
                                            modifier = Modifier.weight(1f),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.WarningAmber,
                                                contentDescription = null,
                                                tint = extendedColors.statusPending,
                                                modifier = Modifier.size(18.dp),
                                            )
                                            Text(
                                                text = stringResource(R.string.settings_fsi_warning),
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurface,
                                            )
                                        }
                                        TextButton(
                                            onClick = { PermissionHelper.openFullScreenIntentSettings(context) },
                                            modifier = Modifier
                                                .height(48.dp)
                                                .testTag("settings_grant_fsi_button"),
                                        ) {
                                            Text(stringResource(R.string.action_grant))
                                        }
                                    }
                                }
                            }

                            FilledTonalButton(
                                onClick = {
                                    context.startActivity(
                                        Intent(context, LockScreenLyricsActivity::class.java)
                                    )
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("preview_lockscreen_button"),
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                ),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Fullscreen,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(text = stringResource(R.string.action_preview_lockscreen))
                            }

                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                            // Lyrics Style: Word by word / Full lines
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = stringResource(R.string.settings_lyrics_style),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                SingleChoiceSegmentedButtonRow(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("lyrics_style_selector"),
                                ) {
                                    val styles = listOf(
                                        LyricsStyle.WORD_BY_WORD to R.string.lyrics_style_word_by_word,
                                        LyricsStyle.FULL_LINES to R.string.lyrics_style_full_lines,
                                    )
                                    styles.forEachIndexed { index, (style, labelRes) ->
                                        SegmentedButton(
                                            selected = state.settings.lyricsStyle == style,
                                            onClick = { viewModel.setLyricsStyle(style) },
                                            shape = SegmentedButtonDefaults.itemShape(
                                                index = index,
                                                count = styles.size,
                                            ),
                                            modifier = Modifier.testTag(
                                                "lyrics_style_${style.name.lowercase()}"
                                            ),
                                        ) {
                                            Text(stringResource(labelRes))
                                        }
                                    }
                                }
                            }

                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                            // Punctuation: Minimal / None / Original (default Minimal)
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = stringResource(R.string.settings_punctuation_mode),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                SingleChoiceSegmentedButtonRow(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("punctuation_mode_selector"),
                                ) {
                                    val modes = listOf(
                                        PunctuationMode.MINIMAL to R.string.punctuation_minimal,
                                        PunctuationMode.NONE to R.string.punctuation_none,
                                        PunctuationMode.ORIGINAL to R.string.punctuation_original,
                                    )
                                    modes.forEachIndexed { index, (mode, labelRes) ->
                                        SegmentedButton(
                                            selected = state.settings.punctuationMode == mode,
                                            onClick = { viewModel.setPunctuationMode(mode) },
                                            shape = SegmentedButtonDefaults.itemShape(
                                                index = index,
                                                count = modes.size,
                                            ),
                                            modifier = Modifier.testTag(
                                                "punctuation_mode_${mode.name.lowercase()}"
                                            ),
                                        ) {
                                            Text(stringResource(labelRes))
                                        }
                                    }
                                }
                                val punctDescRes = when (state.settings.punctuationMode) {
                                    PunctuationMode.MINIMAL -> R.string.punctuation_desc_minimal
                                    PunctuationMode.NONE -> R.string.punctuation_desc_none
                                    PunctuationMode.ORIGINAL -> R.string.punctuation_desc_original
                                }
                                Text(
                                    text = stringResource(punctDescRes),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }

                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                            // Edge glow: On / Off (auto-off when Battery Saver is active) + Corner Radius
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = stringResource(R.string.settings_edge_glow),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                SingleChoiceSegmentedButtonRow(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("edge_glow_selector"),
                                ) {
                                    val options = listOf(
                                        true to R.string.edge_glow_on,
                                        false to R.string.edge_glow_off,
                                    )
                                    options.forEachIndexed { index, (enabled, labelRes) ->
                                        SegmentedButton(
                                            selected = state.settings.edgeGlowEnabled == enabled,
                                            onClick = { viewModel.setEdgeGlowEnabled(enabled) },
                                            shape = SegmentedButtonDefaults.itemShape(
                                                index = index,
                                                count = options.size,
                                            ),
                                            modifier = Modifier.testTag(
                                                if (enabled) "edge_glow_on" else "edge_glow_off"
                                            ),
                                        ) {
                                            Text(stringResource(labelRes))
                                        }
                                    }
                                }

                                Text(
                                    text = stringResource(R.string.settings_edge_glow_desc),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )

                                if (state.settings.edgeGlowEnabled && state.isBatterySaverOn) {
                                    Text(
                                        text = stringResource(R.string.settings_edge_glow_battery_saver_note),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = extendedColors.statusPending,
                                        modifier = Modifier.testTag("edge_glow_battery_saver_note"),
                                    )
                                }

                                if (state.settings.edgeGlowEnabled) {
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = stringResource(R.string.settings_corner_radius),
                                            style = MaterialTheme.typography.titleMedium,
                                            color = MaterialTheme.colorScheme.onSurface,
                                        )
                                        Text(
                                            text = "${state.settings.cornerRadiusDp.roundToInt()} dp",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.testTag("corner_radius_value"),
                                        )
                                    }
                                    Text(
                                        text = stringResource(R.string.settings_corner_radius_desc),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Slider(
                                        value = state.settings.cornerRadiusDp,
                                        onValueChange = { raw ->
                                            viewModel.setCornerRadiusDp(raw.roundToInt().toFloat())
                                        },
                                        valueRange = AppSettings.MIN_CORNER_RADIUS_DP..AppSettings.MAX_CORNER_RADIUS_DP,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("corner_radius_slider"),
                                    )
                                }
                            }

                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                            // Mode B: Ongoing public lock-screen notification
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(end = 12.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.NotificationsActive,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(16.dp),
                                        )
                                        Text(
                                            text = stringResource(R.string.settings_mode_notification_title),
                                            style = MaterialTheme.typography.titleMedium,
                                            color = MaterialTheme.colorScheme.onSurface,
                                        )
                                    }
                                    Text(
                                        text = stringResource(R.string.settings_mode_notification_desc),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Switch(
                                    checked = state.settings.ongoingNotificationEnabled,
                                    onCheckedChange = { enabled ->
                                        viewModel.setOngoingNotificationEnabled(context, enabled)
                                    },
                                    modifier = Modifier.testTag("settings_ongoing_notif_switch"),
                                )
                            }
                        }
                    }
                }

                // 2. Appearance: Theme & Font Size
                item(key = "appearance") {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_appearance_card"),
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
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Palette,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp),
                                )
                                Text(
                                    text = stringResource(R.string.settings_section_appearance),
                                    style = MaterialTheme.typography.titleLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }

                            SingleChoiceSegmentedButtonRow(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("theme_mode_selector"),
                            ) {
                                val modes = listOf(
                                    ThemeMode.SYSTEM to R.string.theme_system,
                                    ThemeMode.DARK to R.string.theme_dark,
                                    ThemeMode.LIGHT to R.string.theme_light,
                                )
                                modes.forEachIndexed { index, (mode, labelRes) ->
                                    SegmentedButton(
                                        selected = state.settings.themeMode == mode,
                                        onClick = { viewModel.setThemeMode(mode) },
                                        shape = SegmentedButtonDefaults.itemShape(
                                            index = index,
                                            count = modes.size,
                                        ),
                                        modifier = Modifier.testTag("theme_option_${mode.name.lowercase()}"),
                                    ) {
                                        Text(stringResource(labelRes))
                                    }
                                }
                            }

                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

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
                                        imageVector = Icons.Rounded.FormatSize,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Text(
                                        text = stringResource(R.string.settings_font_size),
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                                Text(
                                    text = "${state.settings.fontSizeSp.roundToInt()} sp",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.testTag("font_size_value"),
                                )
                            }

                            Slider(
                                value = state.settings.fontSizeSp,
                                onValueChange = { raw ->
                                    viewModel.setFontSizeSp(raw.roundToInt().toFloat())
                                },
                                valueRange = 18f..44f,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("font_size_slider"),
                            )

                            Surface(
                                shape = MaterialTheme.shapes.medium,
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = stringResource(R.string.settings_font_preview_sample),
                                    fontFamily = OutfitFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = state.settings.fontSizeSp.sp,
                                    lineHeight = (state.settings.fontSizeSp * 1.3f).sp,
                                    textAlign = TextAlign.Center,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 14.dp),
                                )
                            }
                        }
                    }
                }

                // 3. Per-Song Lyric Sync Offset (-5000..+5000 ms, 50 ms steps)
                item(key = "sync_offset_settings") {
                    val hasActiveSong = state.activeSongKey.isNotBlank()
                    val offset = state.activeSongOffsetMs
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_offset_card"),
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
                                        modifier = Modifier.size(20.dp),
                                    )
                                    Text(
                                        text = stringResource(R.string.section_sync_offset),
                                        style = MaterialTheme.typography.titleLarge,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                                Text(
                                    text = if (offset > 0) "+$offset ms" else "$offset ms",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.testTag("settings_offset_value"),
                                )
                            }

                            Text(
                                text = if (hasActiveSong) {
                                    stringResource(R.string.sync_offset_active_track, state.activeSongLabel)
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
                                value = offset.toFloat(),
                                enabled = hasActiveSong,
                                onValueChange = { raw ->
                                    val step = SongOffsetRepository.STEP_MS
                                    val snapped = ((raw / step).roundToInt() * step).coerceIn(
                                        SongOffsetRepository.MIN_OFFSET_MS,
                                        SongOffsetRepository.MAX_OFFSET_MS,
                                    )
                                    viewModel.setCurrentSongOffsetMs(snapped)
                                },
                                valueRange = SongOffsetRepository.MIN_OFFSET_MS.toFloat()..SongOffsetRepository.MAX_OFFSET_MS.toFloat(),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("settings_offset_slider"),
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
                                    onClick = { viewModel.resetCurrentSongOffsetMs() },
                                    enabled = hasActiveSong && offset != 0,
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("settings_offset_reset"),
                                ) {
                                    Text(stringResource(R.string.action_reset))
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

                // 4. Per-App Allowlist Header & Filter
                item(key = "allowlist_header") {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_allowlist_card"),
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
                                        imageVector = Icons.Rounded.Apps,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp),
                                    )
                                    Text(
                                        text = stringResource(R.string.settings_section_allowlist),
                                        style = MaterialTheme.typography.titleLarge,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                }

                                if (state.settings.allowedPackages.isNotEmpty()) {
                                    TextButton(
                                        onClick = { viewModel.allowAllApps() },
                                        modifier = Modifier
                                            .height(48.dp)
                                            .testTag("allowlist_reset_all_button"),
                                    ) {
                                        Text(stringResource(R.string.action_allow_all))
                                    }
                                }
                            }

                            Text(
                                text = if (state.settings.allowedPackages.isEmpty()) {
                                    stringResource(R.string.settings_allowlist_all_desc)
                                } else {
                                    stringResource(
                                        R.string.settings_allowlist_custom_desc,
                                        state.settings.allowedPackages.size,
                                    )
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )

                            OutlinedTextField(
                                value = state.searchQuery,
                                onValueChange = { viewModel.setSearchQuery(it) },
                                placeholder = { Text(stringResource(R.string.settings_search_apps_hint)) },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Rounded.Search,
                                        contentDescription = null,
                                    )
                                },
                                trailingIcon = {
                                    if (state.searchQuery.isNotEmpty()) {
                                        IconButton(
                                            onClick = { viewModel.setSearchQuery("") },
                                            modifier = Modifier.size(48.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Close,
                                                contentDescription = stringResource(R.string.cd_clear_search),
                                            )
                                        }
                                    }
                                },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("allowlist_search_input"),
                            )

                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(
                                    selected = !state.showAllInstalledApps,
                                    onClick = { viewModel.setShowAllInstalledApps(false) },
                                    label = { Text(stringResource(R.string.filter_music_apps)) },
                                    modifier = Modifier.testTag("filter_music_apps_chip"),
                                )
                                FilterChip(
                                    selected = state.showAllInstalledApps,
                                    onClick = { viewModel.setShowAllInstalledApps(true) },
                                    label = { Text(stringResource(R.string.filter_all_apps)) },
                                    modifier = Modifier.testTag("filter_all_apps_chip"),
                                )
                            }
                        }
                    }
                }

                if (state.isLoadingApps) {
                    item(key = "allowlist_loading") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 16.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator(
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(28.dp),
                            )
                        }
                    }
                } else {
                    val visibleApps = state.visibleApps
                    if (visibleApps.isEmpty()) {
                        item(key = "allowlist_empty") {
                            Text(
                                text = stringResource(R.string.settings_allowlist_empty),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            )
                        }
                    } else {
                        items(
                            items = visibleApps,
                            key = { "app_${it.packageName}" },
                        ) { app ->
                            val isSelected = app.packageName in state.settings.allowedPackages
                            AllowlistAppRow(
                                app = app,
                                isSelected = isSelected,
                                onToggle = { viewModel.toggleAllowedPackage(app.packageName) },
                            )
                        }
                    }
                }

                // 5. Reliability & Cache Footer
                item(key = "reliability_footer") {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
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
                                        imageVector = Icons.Outlined.BatteryChargingFull,
                                        contentDescription = null,
                                        tint = if (state.permissions.batteryOptimizationExempt) {
                                            extendedColors.statusGranted
                                        } else {
                                            extendedColors.statusPending
                                        },
                                        modifier = Modifier.size(20.dp),
                                    )
                                    Text(
                                        text = stringResource(R.string.perm_battery_title),
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                }

                                if (state.permissions.batteryOptimizationExempt) {
                                    Icon(
                                        imageVector = Icons.Rounded.CheckCircle,
                                        contentDescription = stringResource(R.string.status_granted),
                                        tint = extendedColors.statusGranted,
                                        modifier = Modifier.size(20.dp),
                                    )
                                } else {
                                    FilledTonalButton(
                                        onClick = { PermissionHelper.openBatteryOptimizationSettings(context) },
                                        modifier = Modifier.height(48.dp),
                                    ) {
                                        Text(stringResource(R.string.action_grant))
                                    }
                                }
                            }

                            Text(
                                text = stringResource(R.string.oem_note_body),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )

                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = stringResource(
                                        R.string.settings_cache_summary,
                                        state.cachedLyricsCount,
                                    ),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                OutlinedButton(
                                    onClick = { viewModel.clearLyricsCache() },
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("settings_clear_cache_button"),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.DeleteOutline,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(stringResource(R.string.action_clear_cache))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AllowlistAppRow(
    app: AppEntry,
    isSelected: Boolean,
    onToggle: () -> Unit,
) {
    val extendedColors = LocalExtendedColors.current

    Surface(
        shape = MaterialTheme.shapes.medium,
        color = if (isSelected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        border = BorderStroke(
            width = 1.dp,
            color = if (isSelected) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
            } else {
                MaterialTheme.colorScheme.outlineVariant
            },
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle)
            .testTag("allowlist_app_${app.packageName}"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Checkbox(
                checked = isSelected,
                onCheckedChange = { onToggle() },
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = app.label,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (app.wasDetected) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = extendedColors.statusGranted.copy(alpha = 0.16f),
                        ) {
                            Text(
                                text = stringResource(R.string.badge_detected),
                                style = MaterialTheme.typography.labelSmall,
                                color = extendedColors.statusGranted,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
                Text(
                    text = app.packageName,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
