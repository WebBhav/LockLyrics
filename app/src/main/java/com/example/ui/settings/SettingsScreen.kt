package com.example.ui.settings

import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BatteryChargingFull
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FormatSize
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.lyrics.LyricsCatalog
import com.example.data.lyrics.ProviderResult
import com.example.data.lyrics.ProviderTestOutcome
import com.example.data.lyrics.SongOffsetRepository
import com.example.data.settings.AppSettings
import com.example.data.settings.LyricsStyle
import com.example.data.settings.ThemeMode
import com.example.domain.lyrics.TimingQuality
import com.example.domain.lyrics.PunctuationMode
import com.example.ui.lockscreen.LockScreenLyricsActivity
import com.example.ui.theme.LocalExtendedColors
import com.example.ui.theme.OutfitFontFamily
import com.example.ui.theme.SpotifyGreen
import com.example.ui.theme.SpotifyPillSelector
import com.example.ui.theme.SpotifyPrimaryButton
import com.example.ui.theme.SpotifySecondaryButton
import com.example.ui.theme.spotifyCardColors
import com.example.ui.theme.spotifyCardElevation
import com.example.ui.theme.spotifyCheckboxColors
import com.example.ui.theme.spotifyFilterChipColors
import com.example.ui.theme.spotifySliderColors
import com.example.ui.theme.spotifySwitchColors
import com.example.util.PermissionHelper
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    modifier: Modifier = Modifier,
    applyBottomNavPadding: Boolean = false,
) {
    val context = LocalContext.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val extendedColors = LocalExtendedColors.current
    var advancedExpanded by rememberSaveable { mutableStateOf(false) }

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
                verticalArrangement = Arrangement.spacedBy(24.dp),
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
                        shape = RoundedCornerShape(8.dp),
                        colors = spotifyCardColors(),
                        elevation = spotifyCardElevation(),
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Lock,
                                    contentDescription = null,
                                    tint = extendedColors.greenTextOrIcon,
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
                                    colors = spotifySwitchColors(),
                                    modifier = Modifier.testTag("settings_fullscreen_switch"),
                                )
                            }

                            if (state.settings.lockScreenActivityEnabled) {
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("settings_lockscreen_policy_note"),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(12.dp),
                                        verticalAlignment = Alignment.Top,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Info,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier
                                                .padding(top = 2.dp)
                                                .size(18.dp),
                                        )
                                        Text(
                                            text = stringResource(R.string.settings_lockscreen_policy_note),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                }
                            }

                            SpotifyPrimaryButton(
                                onClick = {
                                    context.startActivity(
                                        Intent(context, LockScreenLyricsActivity::class.java)
                                    )
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("preview_lockscreen_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Fullscreen,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = stringResource(R.string.action_preview_lockscreen),
                                    style = MaterialTheme.typography.labelLarge,
                                )
                            }

                            HorizontalDivider(color = extendedColors.divider)

                            // Lyrics Style: Word by word / Full lines
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(
                                    text = stringResource(R.string.settings_lyrics_style),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                SpotifyPillSelector(
                                    options = listOf(
                                        LyricsStyle.WORD_BY_WORD to stringResource(R.string.lyrics_style_word_by_word),
                                        LyricsStyle.FULL_LINES to stringResource(R.string.lyrics_style_full_lines),
                                    ),
                                    selected = state.settings.lyricsStyle,
                                    onSelect = { viewModel.setLyricsStyle(it) },
                                    optionTestTag = { "lyrics_style_${it.name.lowercase()}" },
                                    modifier = Modifier.testTag("lyrics_style_selector"),
                                )
                            }

                            HorizontalDivider(color = extendedColors.divider)

                            // Words on screen: 2 / 3 / 4 / 5 (default 4)
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(
                                    text = stringResource(R.string.settings_words_on_screen),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                SpotifyPillSelector(
                                    options = listOf(2, 3, 4, 5).map { it to it.toString() },
                                    selected = state.settings.wordsOnScreen,
                                    onSelect = { viewModel.setWordsOnScreen(it) },
                                    optionTestTag = { "words_on_screen_$it" },
                                    modifier = Modifier.testTag("words_on_screen_selector"),
                                )
                                Text(
                                    text = stringResource(R.string.settings_words_on_screen_desc),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }

                            HorizontalDivider(color = extendedColors.divider)

                            // Depth dust: On / Off (default On; auto-off in Battery Saver)
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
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
                                            text = stringResource(R.string.settings_depth_dust_title),
                                            style = MaterialTheme.typography.titleMedium,
                                            color = MaterialTheme.colorScheme.onSurface,
                                        )
                                        Text(
                                            text = stringResource(R.string.settings_depth_dust_desc),
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    Switch(
                                        checked = state.settings.depthDustEnabled,
                                        onCheckedChange = { viewModel.setDepthDustEnabled(it) },
                                        colors = spotifySwitchColors(),
                                        modifier = Modifier.testTag("settings_depth_dust_switch"),
                                    )
                                }
                                if (state.settings.depthDustEnabled && state.isBatterySaverOn) {
                                    Text(
                                        text = stringResource(R.string.settings_depth_dust_battery_saver_note),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = extendedColors.statusPending,
                                        modifier = Modifier.testTag("depth_dust_battery_saver_note"),
                                    )
                                }
                            }

                            if (state.hasTiltSensor) {
                                HorizontalDivider(color = extendedColors.divider)

                                // Tilt parallax: On / Off (default On; hidden if no sensor exists)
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
                                            text = stringResource(R.string.settings_tilt_parallax_title),
                                            style = MaterialTheme.typography.titleMedium,
                                            color = MaterialTheme.colorScheme.onSurface,
                                        )
                                        Text(
                                            text = stringResource(R.string.settings_tilt_parallax_desc),
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    Switch(
                                        checked = state.settings.tiltParallaxEnabled,
                                        onCheckedChange = { viewModel.setTiltParallaxEnabled(it) },
                                        colors = spotifySwitchColors(),
                                        modifier = Modifier.testTag("settings_tilt_parallax_switch"),
                                    )
                                }
                            }

                            HorizontalDivider(color = extendedColors.divider)

                            // Punctuation: Minimal / None / Original (default Minimal)
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(
                                    text = stringResource(R.string.settings_punctuation_mode),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                SpotifyPillSelector(
                                    options = listOf(
                                        PunctuationMode.MINIMAL to stringResource(R.string.punctuation_minimal),
                                        PunctuationMode.NONE to stringResource(R.string.punctuation_none),
                                        PunctuationMode.ORIGINAL to stringResource(R.string.punctuation_original),
                                    ),
                                    selected = state.settings.punctuationMode,
                                    onSelect = { viewModel.setPunctuationMode(it) },
                                    optionTestTag = { "punctuation_mode_${it.name.lowercase()}" },
                                    modifier = Modifier.testTag("punctuation_mode_selector"),
                                )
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

                            HorizontalDivider(color = extendedColors.divider)

                            // Edge glow: On / Off (auto-off in Battery Saver) + Corner Radius
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(
                                    text = stringResource(R.string.settings_edge_glow),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                SpotifyPillSelector(
                                    options = listOf(
                                        true to stringResource(R.string.edge_glow_on),
                                        false to stringResource(R.string.edge_glow_off),
                                    ),
                                    selected = state.settings.edgeGlowEnabled,
                                    onSelect = { viewModel.setEdgeGlowEnabled(it) },
                                    optionTestTag = { if (it) "edge_glow_on" else "edge_glow_off" },
                                    modifier = Modifier.testTag("edge_glow_selector"),
                                )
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
                                            color = extendedColors.greenTextOrIcon,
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
                                        colors = spotifySliderColors(),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("corner_radius_slider"),
                                    )
                                }
                            }

                            HorizontalDivider(color = extendedColors.divider)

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
                                            tint = extendedColors.greenTextOrIcon,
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
                                    colors = spotifySwitchColors(),
                                    modifier = Modifier.testTag("settings_ongoing_notif_switch"),
                                )
                            }

                            HorizontalDivider(color = extendedColors.divider)

                            // Break delay before showing Music Card (6 s to 30 s, default 10 s, 1 s steps)
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = stringResource(R.string.settings_break_delay_title),
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier
                                            .weight(1f)
                                            .padding(end = 12.dp),
                                    )
                                    Text(
                                        text = "${state.settings.breakMinSeconds} s",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = extendedColors.greenTextOrIcon,
                                        modifier = Modifier.testTag("break_delay_value"),
                                    )
                                }
                                Text(
                                    text = stringResource(R.string.settings_break_delay_desc),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Slider(
                                    value = state.settings.breakMinSeconds.toFloat(),
                                    onValueChange = { raw ->
                                        viewModel.setBreakMinSeconds(raw.roundToInt())
                                    },
                                    valueRange = AppSettings.MIN_BREAK_SECONDS.toFloat()..AppSettings.MAX_BREAK_SECONDS.toFloat(),
                                    steps = (AppSettings.MAX_BREAK_SECONDS - AppSettings.MIN_BREAK_SECONDS - 1),
                                    colors = spotifySliderColors(),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("break_delay_slider"),
                                )
                            }

                            HorizontalDivider(color = extendedColors.divider)

                            // Constellation page: Auto / Off
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(
                                    text = stringResource(R.string.settings_constellation_page_title),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                SpotifyPillSelector(
                                    options = listOf(
                                        true to stringResource(R.string.constellation_page_auto),
                                        false to stringResource(R.string.constellation_page_off),
                                    ),
                                    selected = state.settings.constellationPageEnabled,
                                    onSelect = { viewModel.setConstellationPageEnabled(it) },
                                    optionTestTag = { if (it) "constellation_page_auto" else "constellation_page_off" },
                                    modifier = Modifier.testTag("constellation_page_selector"),
                                )
                                Text(
                                    text = stringResource(R.string.settings_constellation_page_desc),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }

                            HorizontalDivider(color = extendedColors.divider)

                            // Constellation twinkle: On / Off
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(
                                    text = stringResource(R.string.settings_constellation_twinkle_title),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                SpotifyPillSelector(
                                    options = listOf(
                                        true to stringResource(R.string.edge_glow_on),
                                        false to stringResource(R.string.edge_glow_off),
                                    ),
                                    selected = state.settings.constellationTwinkleEnabled,
                                    onSelect = { viewModel.setConstellationTwinkleEnabled(it) },
                                    optionTestTag = { if (it) "constellation_twinkle_on" else "constellation_twinkle_off" },
                                    modifier = Modifier.testTag("constellation_twinkle_selector"),
                                )
                                Text(
                                    text = stringResource(R.string.settings_constellation_twinkle_desc),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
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
                        shape = RoundedCornerShape(8.dp),
                        colors = spotifyCardColors(),
                        elevation = spotifyCardElevation(),
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Palette,
                                    contentDescription = null,
                                    tint = extendedColors.greenTextOrIcon,
                                    modifier = Modifier.size(20.dp),
                                )
                                Text(
                                    text = stringResource(R.string.settings_section_appearance),
                                    style = MaterialTheme.typography.titleLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }

                            SpotifyPillSelector(
                                options = listOf(
                                    ThemeMode.DARK to stringResource(R.string.theme_dark),
                                    ThemeMode.LIGHT to stringResource(R.string.theme_light),
                                    ThemeMode.SYSTEM to stringResource(R.string.theme_system),
                                ),
                                selected = state.settings.themeMode,
                                onSelect = { viewModel.setThemeMode(it) },
                                optionTestTag = { "theme_option_${it.name.lowercase()}" },
                                modifier = Modifier.testTag("theme_mode_selector"),
                            )

                            HorizontalDivider(color = extendedColors.divider)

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
                                        tint = extendedColors.greenTextOrIcon,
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
                                    color = extendedColors.greenTextOrIcon,
                                    modifier = Modifier.testTag("font_size_value"),
                                )
                            }

                            Slider(
                                value = state.settings.fontSizeSp,
                                onValueChange = { raw ->
                                    viewModel.setFontSizeSp(raw.roundToInt().toFloat())
                                },
                                valueRange = 18f..44f,
                                colors = spotifySliderColors(),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("font_size_slider"),
                            )

                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = extendedColors.elevatedSurface,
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

                // 4. Per-Song Lyric Sync Offset (-5000..+5000 ms, 50 ms steps)
                item(key = "sync_offset_settings") {
                    val hasActiveSong = state.activeSongKey.isNotBlank()
                    val offset = state.activeSongOffsetMs
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_offset_card"),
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
                                Text(
                                    text = if (offset > 0) "+$offset ms" else "$offset ms",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = extendedColors.greenTextOrIcon,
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
                                colors = spotifySliderColors(),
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
                                SpotifySecondaryButton(
                                    onClick = { viewModel.resetCurrentSongOffsetMs() },
                                    enabled = hasActiveSong && offset != 0,
                                    modifier = Modifier.testTag("settings_offset_reset"),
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

                // 5. Per-App Allowlist Header & Filter
                item(key = "allowlist_header") {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_allowlist_card"),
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
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Apps,
                                        contentDescription = null,
                                        tint = extendedColors.greenTextOrIcon,
                                        modifier = Modifier.size(20.dp),
                                    )
                                    Text(
                                        text = stringResource(R.string.settings_section_allowlist),
                                        style = MaterialTheme.typography.titleLarge,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                }

                                if (state.settings.allowedPackages.isNotEmpty()) {
                                    SpotifySecondaryButton(
                                        onClick = { viewModel.allowAllApps() },
                                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                                        modifier = Modifier.testTag("allowlist_reset_all_button"),
                                    ) {
                                        Text(
                                            text = stringResource(R.string.action_allow_all),
                                            style = MaterialTheme.typography.labelLarge,
                                        )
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
                                shape = RoundedCornerShape(8.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = SpotifyGreen,
                                    unfocusedBorderColor = extendedColors.divider,
                                    cursorColor = SpotifyGreen,
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("allowlist_search_input"),
                            )

                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(
                                    selected = !state.showAllInstalledApps,
                                    onClick = { viewModel.setShowAllInstalledApps(false) },
                                    label = { Text(stringResource(R.string.filter_music_apps)) },
                                    shape = CircleShape,
                                    border = null,
                                    colors = spotifyFilterChipColors(),
                                    modifier = Modifier.testTag("filter_music_apps_chip"),
                                )
                                FilterChip(
                                    selected = state.showAllInstalledApps,
                                    onClick = { viewModel.setShowAllInstalledApps(true) },
                                    label = { Text(stringResource(R.string.filter_all_apps)) },
                                    shape = CircleShape,
                                    border = null,
                                    colors = spotifyFilterChipColors(),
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
                                color = SpotifyGreen,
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

                // 6. Reliability & Cache Footer
                item(key = "reliability_footer") {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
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
                                        modifier = Modifier.size(22.dp),
                                    )
                                } else {
                                    SpotifyPrimaryButton(
                                        onClick = { PermissionHelper.openBatteryOptimizationSettings(context) },
                                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                                    ) {
                                        Text(
                                            text = stringResource(R.string.action_grant),
                                            style = MaterialTheme.typography.labelLarge,
                                        )
                                    }
                                }
                            }

                            Text(
                                text = stringResource(R.string.oem_note_body),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )

                            HorizontalDivider(color = extendedColors.divider)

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
                                SpotifySecondaryButton(
                                    onClick = { viewModel.clearLyricsCache() },
                                    modifier = Modifier.testTag("settings_clear_cache_button"),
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
                                    )
                                }
                            }
                        }
                    }
                }

                // 7. Advanced (collapsed by default — holds Lyrics sources & live provider tester)
                item(key = "advanced_section") {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("settings_advanced_card"),
                            shape = RoundedCornerShape(8.dp),
                            colors = spotifyCardColors(),
                            elevation = spotifyCardElevation(),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 56.dp)
                                    .clickable { advancedExpanded = !advancedExpanded }
                                    .padding(horizontal = 16.dp, vertical = 14.dp)
                                    .testTag("settings_advanced_toggle"),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(
                                        text = stringResource(R.string.settings_section_advanced),
                                        style = MaterialTheme.typography.titleLarge,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    Text(
                                        text = stringResource(R.string.settings_advanced_subtitle),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Icon(
                                    imageVector = if (advancedExpanded) {
                                        Icons.Rounded.ExpandLess
                                    } else {
                                        Icons.Rounded.ExpandMore
                                    },
                                    contentDescription = stringResource(
                                        if (advancedExpanded) {
                                            R.string.cd_collapse_advanced
                                        } else {
                                            R.string.cd_expand_advanced
                                        }
                                    ),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }

                        AnimatedVisibility(visible = advancedExpanded) {
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Card(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("settings_break_diagnostics_card"),
                                    shape = RoundedCornerShape(8.dp),
                                    colors = spotifyCardColors(),
                                    elevation = spotifyCardElevation(),
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(16.dp),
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
                                                text = stringResource(R.string.settings_break_diagnostics_title),
                                                style = MaterialTheme.typography.titleMedium,
                                                color = MaterialTheme.colorScheme.onSurface,
                                            )
                                            Text(
                                                text = stringResource(R.string.settings_break_diagnostics_desc),
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                        Switch(
                                            checked = state.settings.breakDiagnosticsEnabled,
                                            onCheckedChange = { viewModel.setBreakDiagnosticsEnabled(it) },
                                            colors = spotifySwitchColors(),
                                            modifier = Modifier.testTag("settings_break_diagnostics_switch"),
                                        )
                                    }
                                }

                                LyricsSourcesCard(
                                    enabledProviderIds = state.settings.enabledProviders,
                                    providerOrder = state.settings.providerOrder,
                                    activeSourceName = state.activeSourceName,
                                    activeTimingQuality = state.activeTimingQuality,
                                    activeWordTimingReal = state.activeWordTimingReal,
                                    activeFromCache = state.activeFromCache,
                                    hasActiveSong = state.activeSongKey.isNotBlank(),
                                    isTesting = state.isTestingProviders,
                                    testTrackLabel = state.providerTestTrackLabel,
                                    testResults = state.providerTestResults,
                                    onToggleProvider = { viewModel.toggleProviderEnabled(it) },
                                    onMoveProviderUp = { viewModel.moveProviderUp(it) },
                                    onMoveProviderDown = { viewModel.moveProviderDown(it) },
                                    onTestCurrentSong = { viewModel.testProvidersWithCurrentSong() },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LyricsSourcesCard(
    enabledProviderIds: Set<String>,
    providerOrder: List<String>,
    activeSourceName: String,
    activeTimingQuality: TimingQuality,
    activeWordTimingReal: Boolean,
    activeFromCache: Boolean,
    hasActiveSong: Boolean,
    isTesting: Boolean,
    testTrackLabel: String,
    testResults: List<ProviderTestOutcome>,
    onToggleProvider: (String) -> Unit,
    onMoveProviderUp: (String) -> Unit,
    onMoveProviderDown: (String) -> Unit,
    onTestCurrentSong: () -> Unit,
) {
    val extendedColors = LocalExtendedColors.current
    val uriHandler = LocalUriHandler.current
    val normalizedOrder = LyricsCatalog.normalizeOrder(providerOrder)
    val orderedDescriptors = normalizedOrder.mapNotNull { id -> LyricsCatalog.descriptorFor(id) }
    val resultsById = testResults.associateBy { it.providerId.lowercase() }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("settings_lyrics_sources_card"),
        shape = RoundedCornerShape(8.dp),
        colors = spotifyCardColors(),
        elevation = spotifyCardElevation(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.CloudQueue,
                    contentDescription = null,
                    tint = extendedColors.greenTextOrIcon,
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    text = stringResource(R.string.settings_section_lyrics_sources),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }

            if (hasActiveSong && activeSourceName.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = extendedColors.elevatedSurface,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        val timingSummary = when (activeTimingQuality) {
                            TimingQuality.WORD -> if (activeWordTimingReal) {
                                stringResource(R.string.settings_timing_word_real)
                            } else {
                                stringResource(R.string.settings_timing_word_estimated)
                            }
                            TimingQuality.LINE -> stringResource(R.string.settings_timing_line_estimated)
                            TimingQuality.PLAIN -> stringResource(R.string.provider_result_plain)
                            TimingQuality.NONE -> stringResource(R.string.provider_result_not_found)
                        }
                        val cacheSuffix = if (activeFromCache) " · Cache" else ""
                        Text(
                            text = stringResource(
                                R.string.settings_active_source_summary,
                                activeSourceName,
                                cacheSuffix,
                            ),
                            style = MaterialTheme.typography.titleSmall,
                            color = extendedColors.greenTextOrIcon,
                        )
                        Text(
                            text = timingSummary,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        val attribution = LyricsCatalog.attributionForSourceName(activeSourceName)
                        if (attribution != null) {
                            val (label, url) = attribution
                            Text(
                                text = stringResource(R.string.settings_source_credit_link, label, url),
                                style = MaterialTheme.typography.bodySmall.copy(
                                    textDecoration = TextDecoration.Underline,
                                ),
                                color = extendedColors.greenTextOrIcon,
                                modifier = Modifier
                                    .clickable { runCatching { uriHandler.openUri(url) } }
                                    .padding(vertical = 8.dp)
                                    .heightIn(min = 32.dp)
                                    .testTag("active_source_attribution_link"),
                            )
                        }
                    }
                }
            }

            Text(
                text = stringResource(R.string.settings_sources_priority_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            // Active / available providers with enable switch and priority controls
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                orderedDescriptors.forEachIndexed { idx, descriptor ->
                    val isEnabled = descriptor.id in enabledProviderIds
                    val testOutcome = resultsById[descriptor.id.lowercase()]
                        ?: testResults.firstOrNull { it.providerName.equals(descriptor.displayName, ignoreCase = true) }

                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = extendedColors.elevatedSurface,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("provider_row_${descriptor.id}"),
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(end = 8.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(
                                        text = "${idx + 1}. ${descriptor.displayName}",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    Text(
                                        text = descriptor.timingBadge,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = extendedColors.greenTextOrIcon,
                                    )
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    IconButton(
                                        onClick = { onMoveProviderUp(descriptor.id) },
                                        enabled = idx > 0,
                                        modifier = Modifier.testTag("provider_up_${descriptor.id}"),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.ArrowUpward,
                                            contentDescription = stringResource(R.string.cd_move_provider_up, descriptor.displayName),
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                    IconButton(
                                        onClick = { onMoveProviderDown(descriptor.id) },
                                        enabled = idx < orderedDescriptors.lastIndex,
                                        modifier = Modifier.testTag("provider_down_${descriptor.id}"),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.ArrowDownward,
                                            contentDescription = stringResource(R.string.cd_move_provider_down, descriptor.displayName),
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                    Switch(
                                        checked = isEnabled,
                                        onCheckedChange = { onToggleProvider(descriptor.id) },
                                        colors = spotifySwitchColors(),
                                        modifier = Modifier.testTag("provider_switch_${descriptor.id}"),
                                    )
                                }
                            }

                            Text(
                                text = descriptor.catalogueNote,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )

                            if (descriptor.attributionUrl.isNotBlank()) {
                                Text(
                                    text = descriptor.attributionNote,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        textDecoration = TextDecoration.Underline,
                                    ),
                                    color = extendedColors.greenTextOrIcon.copy(alpha = 0.9f),
                                    modifier = Modifier
                                        .clickable { runCatching { uriHandler.openUri(descriptor.attributionUrl) } }
                                        .padding(vertical = 4.dp)
                                        .testTag("provider_attribution_${descriptor.id}"),
                                )
                            }

                            if (testOutcome != null) {
                                val (statusText, statusColor) = when (val res = testOutcome.result) {
                                    is ProviderResult.Synced -> {
                                        val qualityTag = if (res.timingQuality == TimingQuality.WORD) {
                                            "WORD (real)"
                                        } else {
                                            "LINE (est. words)"
                                        }
                                        val viaLabel = res.resolvedSourceName
                                            ?.takeIf { it.isNotBlank() && !it.equals(testOutcome.providerName, ignoreCase = true) }
                                            ?.let { " · $it" }
                                            .orEmpty()
                                        "${stringResource(R.string.provider_result_synced)} · $qualityTag$viaLabel" to extendedColors.statusGranted
                                    }
                                    is ProviderResult.PlainOnly ->
                                        "${stringResource(R.string.provider_result_plain)} · PLAIN" to extendedColors.statusPending
                                    ProviderResult.Instrumental ->
                                        stringResource(R.string.provider_result_instrumental) to MaterialTheme.colorScheme.onSurfaceVariant
                                    ProviderResult.NotFound ->
                                        stringResource(R.string.provider_result_not_found) to MaterialTheme.colorScheme.onSurfaceVariant
                                    is ProviderResult.Error -> {
                                        if (res.requiresAuth) {
                                            res.reason to extendedColors.statusPending
                                        } else {
                                            stringResource(R.string.provider_result_error, res.reason) to extendedColors.error
                                        }
                                    }
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = statusText,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = statusColor,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = "${testOutcome.elapsedMs} ms",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (testTrackLabel.isNotBlank() && (isTesting || testResults.isNotEmpty())) {
                Text(
                    text = if (isTesting) {
                        stringResource(R.string.settings_test_sources_testing)
                    } else {
                        stringResource(R.string.settings_test_sources_tested_for, testTrackLabel)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            } else if (!hasActiveSong) {
                Text(
                    text = stringResource(R.string.settings_test_sources_no_song),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            SpotifySecondaryButton(
                onClick = onTestCurrentSong,
                enabled = hasActiveSong && !isTesting,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("test_lyrics_sources_button"),
            ) {
                if (isTesting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = SpotifyGreen,
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Science,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.action_test_with_current_song),
                    style = MaterialTheme.typography.labelLarge,
                )
            }

            HorizontalDivider(color = extendedColors.divider)

            // Unverified / unavailable sources shown honestly without dead switches
            Text(
                text = stringResource(R.string.settings_sources_unavailable_header),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                LyricsCatalog.unavailableDescriptors.forEach { item ->
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("provider_unavailable_${item.id}"),
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = item.displayName,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = item.timingBadge,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Text(
                                text = item.unavailableReason,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                            )
                        }
                    }
                }
            }

            HorizontalDivider(color = extendedColors.divider)

            Text(
                text = stringResource(R.string.settings_sources_attribution),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
            )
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
        shape = RoundedCornerShape(8.dp),
        color = if (isSelected) {
            extendedColors.elevatedSurface
        } else {
            MaterialTheme.colorScheme.surface
        },
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle)
            .testTag("allowlist_app_${app.packageName}"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Checkbox(
                checked = isSelected,
                onCheckedChange = { onToggle() },
                colors = spotifyCheckboxColors(),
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
                            shape = CircleShape,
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
