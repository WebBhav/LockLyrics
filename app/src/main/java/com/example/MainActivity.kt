package com.example

import android.content.Intent
import android.os.Bundle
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.data.settings.AppSettings
import com.example.service.LyricsNotificationHelper
import com.example.ui.debug.DebugScreen
import com.example.ui.debug.DebugViewModel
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

    private val openLyricsSignal = MutableStateFlow(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleNavigationIntent(intent)

        val container = (application as LockLyricsApp).container

        setContent {
            val settings by container.settingsRepository.settings.collectAsStateWithLifecycle(
                initialValue = AppSettings(),
            )
            val shouldOpenLyrics by openLyricsSignal.collectAsStateWithLifecycle()

            val debugViewModel: DebugViewModel = viewModel(
                factory = DebugViewModel.factory(
                    nowPlayingRepository = container.nowPlayingRepository,
                    settingsRepository = container.settingsRepository,
                    lyricsRepository = container.lyricsRepository,
                    syncEngine = container.syncEngine,
                ),
            )
            val settingsViewModel: SettingsViewModel = viewModel(
                factory = SettingsViewModel.factory(
                    settingsRepository = container.settingsRepository,
                    nowPlayingRepository = container.nowPlayingRepository,
                    lyricsRepository = container.lyricsRepository,
                    syncEngine = container.syncEngine,
                ),
            )

            LockLyricsTheme(themeMode = settings.themeMode) {
                LockLyricsHomeShell(
                    debugViewModel = debugViewModel,
                    settingsViewModel = settingsViewModel,
                    openLyricsSignal = shouldOpenLyrics,
                    onConsumeOpenLyricsSignal = { openLyricsSignal.value = false },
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
        if (intent?.getBooleanExtra(LyricsNotificationHelper.EXTRA_OPEN_LYRICS, false) == true) {
            openLyricsSignal.value = true
        }
    }
}

@Composable
private fun LockLyricsHomeShell(
    debugViewModel: DebugViewModel,
    settingsViewModel: SettingsViewModel,
    openLyricsSignal: Boolean,
    onConsumeOpenLyricsSignal: () -> Unit,
) {
    val state by debugViewModel.uiState.collectAsStateWithLifecycle()
    var selectedTab by rememberSaveable { mutableStateOf(HomeTab.DASHBOARD) }

    LaunchedEffect(openLyricsSignal) {
        if (openLyricsSignal) {
            selectedTab = HomeTab.LYRICS
            onConsumeOpenLyricsSignal()
        }
    }

    BackHandler(enabled = selectedTab != HomeTab.DASHBOARD) {
        selectedTab = HomeTab.DASHBOARD
    }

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
                        HomeTab.LYRICS -> LyricsScreen(
                            syncState = state.syncState,
                            fontSizeSp = state.settings.fontSizeSp,
                            onOffsetChange = { debugViewModel.setOffsetMs(it) },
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
                        HomeTab.LYRICS -> LyricsScreen(
                            syncState = state.syncState,
                            fontSizeSp = state.settings.fontSizeSp,
                            onOffsetChange = { debugViewModel.setOffsetMs(it) },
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
