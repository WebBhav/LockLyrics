package com.example

import android.content.Intent
import android.os.Bundle
import android.os.PowerManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.Lyrics
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.data.settings.AppSettings
import com.example.data.settings.LyricsStyle
import com.example.service.LyricsNotificationHelper
import com.example.ui.debug.DebugScreen
import com.example.ui.debug.DebugViewModel
import com.example.ui.lyrics.KineticLyricsScreen
import com.example.ui.lyrics.LyricsControlActions
import com.example.ui.lyrics.LyricsScreen
import com.example.ui.settings.SettingsScreen
import com.example.ui.settings.SettingsViewModel
import com.example.ui.theme.LockLyricsTheme
import kotlinx.coroutines.flow.MutableStateFlow

private enum class HomeTab(
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String,
) {
    DASHBOARD(
        labelRes = R.string.nav_dashboard,
        selectedIcon = Icons.Rounded.Dashboard,
        unselectedIcon = Icons.Outlined.Dashboard,
        testTag = "nav_dashboard",
    ),
    LYRICS(
        labelRes = R.string.nav_lyrics,
        selectedIcon = Icons.Rounded.Lyrics,
        unselectedIcon = Icons.Outlined.Lyrics,
        testTag = "nav_lyrics",
    ),
    SETTINGS(
        labelRes = R.string.nav_settings,
        selectedIcon = Icons.Rounded.Tune,
        unselectedIcon = Icons.Outlined.Tune,
        testTag = "nav_settings",
    ),
}

class MainActivity : ComponentActivity() {

    private val externalTabSignal = MutableStateFlow<HomeTab?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleNavigationIntent(intent)

        val container = (application as LockLyricsApp).container

        setContent {
            val settings by container.settingsRepository.settings.collectAsStateWithLifecycle(
                initialValue = AppSettings(),
            )
            val externalTargetTab by externalTabSignal.collectAsStateWithLifecycle()

            val debugViewModel: DebugViewModel = viewModel(
                factory = DebugViewModel.factory(
                    nowPlayingRepository = container.nowPlayingRepository,
                    controlsRepository = container.controlsRepository,
                    settingsRepository = container.settingsRepository,
                    lyricsRepository = container.lyricsRepository,
                    songOffsetRepository = container.songOffsetRepository,
                    syncEngine = container.syncEngine,
                ),
            )
            val settingsViewModel: SettingsViewModel = viewModel(
                factory = SettingsViewModel.factory(
                    settingsRepository = container.settingsRepository,
                    nowPlayingRepository = container.nowPlayingRepository,
                    lyricsRepository = container.lyricsRepository,
                    songOffsetRepository = container.songOffsetRepository,
                    syncEngine = container.syncEngine,
                ),
            )

            LockLyricsTheme(themeMode = settings.themeMode) {
                LockLyricsHomeShell(
                    debugViewModel = debugViewModel,
                    settingsViewModel = settingsViewModel,
                    externalTargetTab = externalTargetTab,
                    onConsumeExternalTab = { externalTabSignal.value = null },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleNavigationIntent(intent)
    }

    private fun handleNavigationIntent(intent: Intent?) {
        when {
            intent?.getBooleanExtra(LyricsNotificationHelper.EXTRA_OPEN_SETTINGS, false) == true -> {
                externalTabSignal.value = HomeTab.SETTINGS
            }
            intent?.getBooleanExtra(LyricsNotificationHelper.EXTRA_OPEN_LYRICS, false) == true -> {
                externalTabSignal.value = HomeTab.LYRICS
            }
        }
    }
}

@Composable
private fun LockLyricsHomeShell(
    debugViewModel: DebugViewModel,
    settingsViewModel: SettingsViewModel,
    externalTargetTab: HomeTab?,
    onConsumeExternalTab: () -> Unit,
) {
    val context = LocalContext.current
    val powerManager = remember(context) { context.getSystemService(PowerManager::class.java) }
    var isBatterySaverOn by remember { mutableStateOf(powerManager?.isPowerSaveMode == true) }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        isBatterySaverOn = powerManager?.isPowerSaveMode == true
    }

    val state by debugViewModel.uiState.collectAsStateWithLifecycle()
    var selectedTab by rememberSaveable { mutableStateOf(HomeTab.DASHBOARD) }

    LaunchedEffect(externalTargetTab) {
        if (externalTargetTab != null) {
            selectedTab = externalTargetTab
            onConsumeExternalTab()
        }
    }

    BackHandler(enabled = selectedTab != HomeTab.DASHBOARD) {
        selectedTab = HomeTab.DASHBOARD
    }

    val previewControlActions = remember(debugViewModel) {
        LyricsControlActions(
            onPlayPause = { debugViewModel.togglePlayPause() },
            onSkipPrevious = { debugViewModel.skipToPrevious() },
            onSkipNext = { debugViewModel.skipToNext() },
            onSeekBackward10s = { debugViewModel.seekBackward10s() },
            onSeekForward10s = { debugViewModel.seekForward10s() },
            onPreviousLyricLine = { debugViewModel.seekToPreviousLyricLine() },
            onNextLyricLine = { debugViewModel.seekToNextLyricLine() },
            onAdjustOffset = { deltaMs -> debugViewModel.adjustCurrentSongOffsetMs(deltaMs) },
            onResetOffset = { debugViewModel.resetCurrentSongOffsetMs() },
            onOpenSettings = { selectedTab = HomeTab.SETTINGS },
        )
    }
    val edgeGlowActive = state.settings.isEdgeGlowActive(isBatterySaverOn)

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavRail = maxWidth >= 840.dp

        if (useNavRail) {
            Row(modifier = Modifier.fillMaxSize()) {
                NavigationRail(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    windowInsets = WindowInsets.safeDrawing,
                ) {
                    HomeTab.entries.forEach { tab ->
                        val isSelected = selectedTab == tab
                        NavigationRailItem(
                            selected = isSelected,
                            onClick = { selectedTab = tab },
                            icon = {
                                Icon(
                                    imageVector = if (isSelected) tab.selectedIcon else tab.unselectedIcon,
                                    contentDescription = stringResource(tab.labelRes),
                                )
                            },
                            label = { Text(stringResource(tab.labelRes)) },
                            modifier = Modifier.testTag(tab.testTag),
                        )
                    }
                }

                Box(modifier = Modifier.weight(1f)) {
                    when (selectedTab) {
                        HomeTab.DASHBOARD -> DebugScreen(
                            viewModel = debugViewModel,
                            onOpenLiveLyrics = { selectedTab = HomeTab.LYRICS },
                            applyBottomNavPadding = false,
                        )
                        HomeTab.LYRICS -> InAppLyricsPreview(
                            state = state,
                            edgeGlowEnabled = edgeGlowActive,
                            controlActions = previewControlActions,
                            onRetry = { debugViewModel.refetchLyrics() },
                        )
                        HomeTab.SETTINGS -> SettingsScreen(
                            viewModel = settingsViewModel,
                            applyBottomNavPadding = false,
                        )
                    }
                }
            }
        } else {
            Scaffold(
                modifier = Modifier.fillMaxSize(),
                containerColor = MaterialTheme.colorScheme.background,
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                bottomBar = {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    ) {
                        HomeTab.entries.forEach { tab ->
                            val isSelected = selectedTab == tab
                            NavigationBarItem(
                                selected = isSelected,
                                onClick = { selectedTab = tab },
                                icon = {
                                    Icon(
                                        imageVector = if (isSelected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = stringResource(tab.labelRes),
                                    )
                                },
                                label = { Text(stringResource(tab.labelRes)) },
                                modifier = Modifier.testTag(tab.testTag),
                            )
                        }
                    }
                },
            ) { innerPadding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(bottom = innerPadding.calculateBottomPadding()),
                ) {
                    when (selectedTab) {
                        HomeTab.DASHBOARD -> DebugScreen(
                            viewModel = debugViewModel,
                            onOpenLiveLyrics = { selectedTab = HomeTab.LYRICS },
                            applyBottomNavPadding = true,
                        )
                        HomeTab.LYRICS -> InAppLyricsPreview(
                            state = state,
                            edgeGlowEnabled = edgeGlowActive,
                            controlActions = previewControlActions,
                            onRetry = { debugViewModel.refetchLyrics() },
                        )
                        HomeTab.SETTINGS -> SettingsScreen(
                            viewModel = settingsViewModel,
                            applyBottomNavPadding = true,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun InAppLyricsPreview(
    state: com.example.ui.debug.DebugUiState,
    edgeGlowEnabled: Boolean,
    controlActions: LyricsControlActions,
    onRetry: () -> Unit,
) {
    when (state.settings.lyricsStyle) {
        LyricsStyle.WORD_BY_WORD -> {
            KineticLyricsScreen(
                syncState = state.syncState,
                capabilities = state.capabilities,
                controlActions = controlActions,
                edgeGlowEnabled = edgeGlowEnabled,
                cornerRadiusDp = state.settings.cornerRadiusDp,
            )
        }

        LyricsStyle.FULL_LINES -> {
            LyricsScreen(
                syncState = state.syncState,
                fontSizeSp = state.settings.fontSizeSp,
                capabilities = state.capabilities,
                controlActions = controlActions,
                onRetry = onRetry,
                edgeGlowEnabled = edgeGlowEnabled,
                cornerRadiusDp = state.settings.cornerRadiusDp,
                tapToRevealControls = false,
            )
        }
    }
}
