package com.example

import android.content.Intent
import android.os.Bundle
import android.os.PowerManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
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
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.data.settings.AppSettings
import com.example.data.settings.LyricsStyle
import com.example.service.LyricsNotificationHelper
import com.example.ui.debug.DebugScreen
import com.example.ui.debug.DebugViewModel
import com.example.ui.intro.LaunchIntro
import com.example.ui.intro.LaunchIntroGate
import com.example.ui.lyrics.KineticLyricsScreen
import com.example.ui.lyrics.LyricsControlActions
import com.example.ui.lyrics.LyricsScreen
import com.example.ui.settings.SettingsScreen
import com.example.ui.settings.SettingsViewModel
import com.example.ui.theme.LocalExtendedColors
import com.example.ui.theme.LockLyricsTheme
import com.example.ui.theme.SpotifyDarkBackground
import com.example.ui.theme.SpotifyLightBackground
import com.example.ui.theme.isDarkThemeFor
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
        installSplashScreen()
        super.onCreate(savedInstanceState)
        applyAppSystemBarStyle(isDark = true)
        handleNavigationIntent(intent)

        val shouldShowLaunchIntro = LaunchIntroGate.shouldShowOnMainActivityCreate(
            context = this,
            intent = intent,
            savedInstanceState = savedInstanceState,
        )

        val container = (application as LockLyricsApp).container

        setContent {
            val settings by container.settingsRepository.settings.collectAsStateWithLifecycle(
                initialValue = AppSettings(),
            )
            val externalTargetTab by externalTabSignal.collectAsStateWithLifecycle()
            val isDark = isDarkThemeFor(settings.themeMode)

            LaunchedEffect(isDark) {
                applyAppSystemBarStyle(isDark = isDark)
            }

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
                var showLaunchIntro by remember { mutableStateOf(shouldShowLaunchIntro) }
                val mainScreenOffsetDp = remember {
                    mutableFloatStateOf(
                        if (shouldShowLaunchIntro) LaunchIntroGate.MAIN_SCREEN_RISE_DP else 0f,
                    )
                }

                Box(modifier = Modifier.fillMaxSize()) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                translationY = mainScreenOffsetDp.floatValue.dp.toPx()
                            },
                    ) {
                        LockLyricsHomeShell(
                            debugViewModel = debugViewModel,
                            settingsViewModel = settingsViewModel,
                            externalTargetTab = externalTargetTab,
                            onConsumeExternalTab = { externalTabSignal.value = null },
                        )
                    }

                    if (showLaunchIntro) {
                        LaunchIntro(
                            onMainScreenOffsetChange = { offsetDp ->
                                mainScreenOffsetDp.floatValue = offsetDp
                            },
                            onFinished = {
                                mainScreenOffsetDp.floatValue = 0f
                                showLaunchIntro = false
                            },
                        )
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleNavigationIntent(intent)
    }

    private fun applyAppSystemBarStyle(isDark: Boolean) {
        if (isDark) {
            val darkScrim = SpotifyDarkBackground.toArgb()
            enableEdgeToEdge(
                statusBarStyle = SystemBarStyle.dark(darkScrim),
                navigationBarStyle = SystemBarStyle.dark(darkScrim),
            )
        } else {
            val lightScrim = SpotifyLightBackground.toArgb()
            enableEdgeToEdge(
                statusBarStyle = SystemBarStyle.light(lightScrim, lightScrim),
                navigationBarStyle = SystemBarStyle.light(lightScrim, lightScrim),
            )
        }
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
    val extendedColors = LocalExtendedColors.current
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
            onSeekTo = { positionMs -> debugViewModel.seekTo(positionMs) },
            onPreviousLyricLine = { debugViewModel.seekToPreviousLyricLine() },
            onNextLyricLine = { debugViewModel.seekToNextLyricLine() },
            onAdjustOffset = { deltaMs -> debugViewModel.adjustCurrentSongOffsetMs(deltaMs) },
            onResetOffset = { debugViewModel.resetCurrentSongOffsetMs() },
            onRetryLyrics = { debugViewModel.retryCurrentSongLyrics() },
            onOpenSettings = { selectedTab = HomeTab.SETTINGS },
        )
    }
    val edgeGlowActive = state.settings.isEdgeGlowActive(isBatterySaverOn)
    val depthDustActive = state.settings.isDepthDustActive(isBatterySaverOn)

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavRail = maxWidth >= 840.dp

        if (useNavRail) {
            Row(modifier = Modifier.fillMaxSize()) {
                NavigationRail(
                    containerColor = MaterialTheme.colorScheme.background,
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
                            colors = NavigationRailItemDefaults.colors(
                                selectedIconColor = extendedColors.greenTextOrIcon,
                                selectedTextColor = extendedColors.greenTextOrIcon,
                                indicatorColor = Color.Transparent,
                                unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            ),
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
                            depthDustEnabled = depthDustActive,
                            controlActions = previewControlActions,
                            onRetry = { debugViewModel.retryCurrentSongLyrics() },
                            onDefaultPageChange = { debugViewModel.setDefaultLyricsPage(it) },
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
                        containerColor = MaterialTheme.colorScheme.background,
                        tonalElevation = 0.dp,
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
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = extendedColors.greenTextOrIcon,
                                    selectedTextColor = extendedColors.greenTextOrIcon,
                                    indicatorColor = Color.Transparent,
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                ),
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
                            depthDustEnabled = depthDustActive,
                            controlActions = previewControlActions,
                            onRetry = { debugViewModel.retryCurrentSongLyrics() },
                            onDefaultPageChange = { debugViewModel.setDefaultLyricsPage(it) },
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
    depthDustEnabled: Boolean,
    controlActions: LyricsControlActions,
    onRetry: () -> Unit,
    onDefaultPageChange: (com.example.data.settings.LyricsPage) -> Unit,
) {
    when (state.settings.lyricsStyle) {
        LyricsStyle.WORD_BY_WORD -> {
            KineticLyricsScreen(
                syncState = state.syncState,
                capabilities = state.capabilities,
                controlActions = controlActions,
                edgeGlowEnabled = edgeGlowEnabled,
                cornerRadiusDp = state.settings.cornerRadiusDp,
                wordsOnScreen = state.settings.wordsOnScreen,
                depthDustEnabled = depthDustEnabled,
                tiltParallaxEnabled = state.settings.tiltParallaxEnabled,
                defaultPage = state.settings.defaultLyricsPage,
                onDefaultPageChange = onDefaultPageChange,
                breakMinMs = state.settings.breakMinMs,
                breakDiagnosticsEnabled = state.settings.breakDiagnosticsEnabled,
                constellationPageEnabled = state.settings.constellationPageEnabled,
                constellationTwinkleEnabled = state.settings.constellationTwinkleEnabled,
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
                defaultPage = state.settings.defaultLyricsPage,
                onDefaultPageChange = onDefaultPageChange,
            )
        }
    }
}
