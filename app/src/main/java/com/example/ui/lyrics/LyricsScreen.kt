package com.example.ui.lyrics

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.MusicOff
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Piano
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.lyrics.LyricsResult
import com.example.data.media.PlaybackCapabilities
import com.example.data.settings.AppSettings
import com.example.data.settings.LyricsPage
import com.example.domain.lyrics.LyricLine
import com.example.domain.sync.SyncState
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.OutfitFontFamily
import java.util.Locale
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val FULL_LINES_OVERLAY_AUTO_HIDE_MS = 4_000L

@Composable
fun LyricsScreen(
    syncState: SyncState,
    fontSizeSp: Float,
    capabilities: PlaybackCapabilities,
    controlActions: LyricsControlActions,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    edgeGlowEnabled: Boolean = true,
    cornerRadiusDp: Float = AppSettings.DEFAULT_CORNER_RADIUS_DP,
    tapToRevealControls: Boolean = false,
    applySafeDrawingInsets: Boolean = true,
    defaultPage: LyricsPage = LyricsPage.LYRICS,
    onDefaultPageChange: ((LyricsPage) -> Unit)? = null,
) {
    val nowPlaying = syncState.nowPlaying
    val paletteColors = rememberAlbumPaletteColors(nowPlaying.albumArt)

    var controlsVisible by remember { mutableStateOf(false) }
    var interactionNonce by remember { mutableIntStateOf(0) }
    var sliderInteracting by remember { mutableStateOf(false) }

    LaunchedEffect(controlsVisible, interactionNonce, tapToRevealControls, sliderInteracting) {
        if (!tapToRevealControls || !controlsVisible || sliderInteracting) return@LaunchedEffect
        delay(FULL_LINES_OVERLAY_AUTO_HIDE_MS)
        controlsVisible = false
    }

    val tapInteraction = remember { MutableInteractionSource() }

    Box(
        modifier = modifier
            .fillMaxSize()
            .then(
                if (tapToRevealControls) {
                    Modifier.clickable(
                        interactionSource = tapInteraction,
                        indication = null,
                        onClick = {
                            controlsVisible = !controlsVisible
                            if (controlsVisible) interactionNonce++
                        },
                    )
                } else {
                    Modifier
                }
            )
            .testTag("lyrics_screen_root"),
    ) {
        KineticPaletteBackdrop(
            albumArt = nowPlaying.albumArt,
            paletteColors = paletteColors,
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (applySafeDrawingInsets) {
                        Modifier.windowInsetsPadding(WindowInsets.safeDrawing)
                    } else {
                        Modifier
                    }
                ),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (!tapToRevealControls) {
                LyricsTopHeader(
                    syncState = syncState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 680.dp)
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                )
            }

            val initialPageIndex = remember { if (defaultPage == LyricsPage.MUSIC_CARD) 1 else 0 }
            val pagerState = rememberPagerState(initialPage = initialPageIndex, pageCount = { 2 })
            val latestOnPageChange by rememberUpdatedState(onDefaultPageChange)
            var indicatorVisible by remember { mutableStateOf(true) }
            var indicatorNonce by remember { mutableIntStateOf(0) }
            LaunchedEffect(pagerState.currentPage) {
                latestOnPageChange?.invoke(if (pagerState.currentPage == 1) LyricsPage.MUSIC_CARD else LyricsPage.LYRICS)
                indicatorVisible = true
                indicatorNonce++
            }
            LaunchedEffect(indicatorNonce) {
                delay(2_200L)
                indicatorVisible = false
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .widthIn(max = 680.dp),
                contentAlignment = Alignment.Center,
            ) {
                HorizontalPager(
                    state = pagerState,
                    userScrollEnabled = !controlsVisible && !sliderInteracting,
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("full_lines_horizontal_pager"),
                ) { page ->
                    if (page == 0) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            when {
                                !nowPlaying.hasTrack || syncState.lyricsResult is LyricsResult.Idle -> {
                                    LyricsEmptyState(
                                        icon = Icons.Rounded.MusicNote,
                                        title = stringResource(R.string.lyrics_idle_title),
                                        subtitle = stringResource(R.string.lyrics_idle_subtitle),
                                    )
                                }

                                syncState.lyricsResult is LyricsResult.Loading -> {
                                    LyricsLoadingState()
                                }

                                syncState.isSynced -> {
                                    SyncedLyricsList(
                                        lines = syncState.lines,
                                        currentIndex = syncState.currentIndex,
                                        fontSizeSp = fontSizeSp,
                                    )
                                }

                                syncState.isPlainOnly -> {
                                    PlainLyricsList(
                                        lines = syncState.plainLines,
                                        fontSizeSp = fontSizeSp,
                                    )
                                }

                                syncState.lyricsResult is LyricsResult.NotFound -> {
                                    val isInstrumental = syncState.lyricsResult.instrumental
                                    LyricsEmptyState(
                                        icon = if (isInstrumental) Icons.Rounded.Piano else Icons.Rounded.MusicOff,
                                        title = if (isInstrumental) {
                                            stringResource(R.string.lyrics_status_instrumental)
                                        } else {
                                            stringResource(R.string.lyrics_not_found_title)
                                        },
                                        subtitle = if (isInstrumental) {
                                            stringResource(R.string.lyrics_instrumental_subtitle)
                                        } else {
                                            stringResource(R.string.lyrics_not_found_subtitle)
                                        },
                                        onRetry = onRetry,
                                    )
                                }

                                syncState.lyricsResult is LyricsResult.Error -> {
                                    LyricsErrorState(
                                        message = syncState.lyricsResult.message,
                                        onRetry = onRetry,
                                    )
                                }
                            }
                        }
                    } else {
                        MusicCard(
                            title = nowPlaying.title,
                            artist = nowPlaying.artist,
                            albumArt = nowPlaying.albumArt,
                            positionMs = syncState.estimatedPositionMs,
                            durationMs = nowPlaying.durationMs,
                            isPlaying = nowPlaying.isPlaying,
                            lyricsResult = syncState.lyricsResult,
                            onRetryLyrics = onRetry,
                        )
                    }
                }

                LyricsPageIndicator(
                    currentPage = pagerState.currentPage,
                    pageCount = 2,
                    visible = indicatorVisible && !controlsVisible,
                    contentDesc = stringResource(R.string.cd_lyrics_page_indicator, pagerState.currentPage + 1, 2),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 12.dp),
                )
            }

            if (!tapToRevealControls && nowPlaying.hasTrack) {
                LyricsControlsDock(
                    syncState = syncState,
                    capabilities = capabilities,
                    actions = controlActions,
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 560.dp)
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                )
            }
        }

        if (tapToRevealControls) {
            LyricsControlOverlay(
                visible = controlsVisible,
                syncState = syncState,
                capabilities = capabilities,
                actions = controlActions,
                onDismiss = { controlsVisible = false },
                onUserInteraction = { interactionNonce++ },
                onAutoHidePausedChange = { paused ->
                    sliderInteracting = paused
                    if (!paused && controlsVisible) interactionNonce++
                },
                applySafeDrawingInsets = applySafeDrawingInsets,
            )
        }

        // Top layer: Full-screen physical-edge glow outside all padding and windowInsetsPadding
        EdgeFlashOverlay(
            enabled = edgeGlowEnabled,
            isPlaying = nowPlaying.isPlaying,
            lineTriggerKey = syncState.currentIndex,
            cornerRadiusDp = cornerRadiusDp,
            tintColor = paletteColors.tintWhite,
        )
    }
}

@Composable
private fun LyricsTopHeader(
    syncState: SyncState,
    modifier: Modifier = Modifier,
) {
    val nowPlaying = syncState.nowPlaying
    val albumBitmap = remember(nowPlaying.albumArt) {
        nowPlaying.albumArt?.asImageBitmap()
    }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color.White.copy(alpha = 0.08f)),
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
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = nowPlaying.title.ifBlank { stringResource(R.string.app_name) },
                    style = MaterialTheme.typography.titleLarge,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("lyrics_header_title"),
                )
                Text(
                    text = when {
                        nowPlaying.artist.isNotBlank() -> nowPlaying.artist
                        nowPlaying.hasTrack -> stringResource(R.string.unknown_artist)
                        else -> stringResource(R.string.app_tagline)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = ElectricCyan.copy(alpha = 0.9f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        if (nowPlaying.hasTrack) {
            val progress = if (nowPlaying.durationMs > 0L) {
                (syncState.estimatedPositionMs.toFloat() / nowPlaying.durationMs.toFloat())
                    .coerceIn(0f, 1f)
            } else {
                0f
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(RoundedCornerShape(999.dp)),
                    color = ElectricCyan,
                    trackColor = Color.White.copy(alpha = 0.18f),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = formatTimeMs(syncState.estimatedPositionMs),
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.72f),
                    )
                    Text(
                        text = formatTimeMs(nowPlaying.durationMs),
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.56f),
                    )
                }
            }
        }
    }
}

@Composable
private fun SyncedLyricsList(
    lines: List<LyricLine>,
    currentIndex: Int,
    fontSizeSp: Float,
) {
    val listState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()
    val isDragged by listState.interactionSource.collectIsDraggedAsState()
    var userOverrideActive by remember { mutableStateOf(false) }

    LaunchedEffect(isDragged) {
        if (isDragged) {
            userOverrideActive = true
        } else if (userOverrideActive) {
            delay(4_000L)
            userOverrideActive = false
        }
    }

    LaunchedEffect(currentIndex, lines, userOverrideActive) {
        if (!userOverrideActive && currentIndex in lines.indices) {
            listState.animateScrollToItem(index = currentIndex, scrollOffset = 0)
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val topPad = (maxHeight * 0.34f).coerceAtLeast(96.dp)
        val bottomPad = (maxHeight * 0.44f).coerceAtLeast(120.dp)

        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .testTag("synced_lyrics_list"),
            contentPadding = PaddingValues(
                top = topPad,
                bottom = bottomPad,
                start = 24.dp,
                end = 24.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            itemsIndexed(
                items = lines,
                key = { idx, line -> "${idx}_${line.timeMs}" },
            ) { index, line ->
                val isCurrent = index == currentIndex
                val distance = if (currentIndex >= 0) abs(index - currentIndex) else index + 1

                val targetAlpha = when {
                    isCurrent -> 1f
                    distance == 1 -> 0.52f
                    distance == 2 -> 0.34f
                    else -> 0.22f
                }
                val targetScale = if (isCurrent) 1.04f else 0.94f

                val animatedAlpha by animateFloatAsState(
                    targetValue = targetAlpha,
                    animationSpec = tween(durationMillis = 260),
                    label = "lyricAlpha",
                )
                val animatedScale by animateFloatAsState(
                    targetValue = targetScale,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = Spring.StiffnessMediumLow,
                    ),
                    label = "lyricScale",
                )

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .graphicsLayer {
                            scaleX = animatedScale
                            scaleY = animatedScale
                        }
                        .alpha(animatedAlpha)
                        .then(
                            if (isCurrent) Modifier.testTag("active_lyric_line") else Modifier
                        ),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = line.text,
                        fontFamily = OutfitFontFamily,
                        fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                        fontSize = fontSizeSp.sp,
                        lineHeight = (fontSizeSp * 1.32f).sp,
                        textAlign = TextAlign.Center,
                        color = if (isCurrent) Color.White else Color.White.copy(alpha = 0.88f),
                    )
                    if (isCurrent) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Box(
                            modifier = Modifier
                                .width(32.dp)
                                .height(3.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(ElectricCyan.copy(alpha = 0.85f)),
                        )
                    }
                }
            }
        }

        // Top & bottom subtle gradient fades
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .height(52.dp)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(Color(0xAA080B12), Color.Transparent),
                    )
                ),
        )
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(64.dp)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(Color.Transparent, Color(0xCC06090F)),
                    )
                ),
        )

        AnimatedVisibility(
            visible = userOverrideActive && currentIndex in lines.indices,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 12.dp),
        ) {
            FilledTonalButton(
                onClick = {
                    userOverrideActive = false
                    coroutineScope.launch {
                        if (currentIndex in lines.indices) {
                            listState.animateScrollToItem(currentIndex, 0)
                        }
                    }
                },
                modifier = Modifier
                    .height(48.dp)
                    .testTag("resume_sync_button"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.MyLocation,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(text = stringResource(R.string.action_resume_sync))
            }
        }
    }
}

@Composable
private fun PlainLyricsList(
    lines: List<String>,
    fontSizeSp: Float,
) {
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Surface(
            shape = RoundedCornerShape(999.dp),
            color = Color.White.copy(alpha = 0.10f),
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
            modifier = Modifier.padding(bottom = 8.dp),
        ) {
            Text(
                text = stringResource(R.string.lyrics_unsynced_badge),
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.85f),
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
            )
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .testTag("plain_lyrics_list"),
            contentPadding = PaddingValues(horizontal = 24.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            items(lines) { line ->
                Text(
                    text = line,
                    fontFamily = OutfitFontFamily,
                    fontWeight = FontWeight.Medium,
                    fontSize = (fontSizeSp * 0.86f).coerceAtLeast(18f).sp,
                    lineHeight = (fontSizeSp * 1.18f).coerceAtLeast(26f).sp,
                    textAlign = TextAlign.Center,
                    color = Color.White.copy(alpha = 0.92f),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun LyricsLoadingState() {
    Column(
        modifier = Modifier
            .padding(32.dp)
            .testTag("lyrics_loading_state"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        CircularProgressIndicator(
            color = ElectricCyan,
            strokeWidth = 3.dp,
            modifier = Modifier.size(36.dp),
        )
        Text(
            text = stringResource(R.string.lyrics_status_loading),
            style = MaterialTheme.typography.titleMedium,
            color = Color.White.copy(alpha = 0.85f),
        )
    }
}

@Composable
private fun LyricsEmptyState(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    onRetry: (() -> Unit)? = null,
) {
    Column(
        modifier = Modifier
            .padding(horizontal = 32.dp)
            .testTag("lyrics_empty_state"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Surface(
            shape = CircleShape,
            color = Color.White.copy(alpha = 0.09f),
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
        ) {
            Box(
                modifier = Modifier.size(72.dp),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = ElectricCyan,
                    modifier = Modifier.size(34.dp),
                )
            }
        }
        Text(
            text = title,
            style = MaterialTheme.typography.headlineSmall,
            color = Color.White,
            textAlign = TextAlign.Center,
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = Color.White.copy(alpha = 0.68f),
            textAlign = TextAlign.Center,
        )
        if (onRetry != null) {
            Spacer(modifier = Modifier.height(4.dp))
            FilledTonalButton(
                onClick = onRetry,
                modifier = Modifier
                    .height(48.dp)
                    .testTag("lyrics_not_found_retry_button"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(text = stringResource(R.string.action_retry_lyrics))
            }
        }
    }
}

@Composable
private fun LyricsErrorState(
    message: String,
    onRetry: () -> Unit,
) {
    Column(
        modifier = Modifier
            .padding(horizontal = 32.dp)
            .testTag("lyrics_error_state"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(
            imageVector = Icons.Rounded.CloudOff,
            contentDescription = null,
            tint = Color(0xFFFF6B8B),
            modifier = Modifier.size(44.dp),
        )
        Text(
            text = stringResource(R.string.lyrics_error_title),
            style = MaterialTheme.typography.headlineSmall,
            color = Color.White,
            textAlign = TextAlign.Center,
        )
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = Color.White.copy(alpha = 0.72f),
            textAlign = TextAlign.Center,
        )
        FilledTonalButton(
            onClick = onRetry,
            modifier = Modifier
                .height(48.dp)
                .testTag("lyrics_retry_button"),
        ) {
            Icon(
                imageVector = Icons.Rounded.Refresh,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(text = stringResource(R.string.action_retry_lyrics))
        }
    }
}

private fun formatTimeMs(durationMs: Long): String {
    val totalSeconds = (durationMs / 1000L).coerceAtLeast(0L)
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    return String.format(Locale.US, "%d:%02d", minutes, seconds)
}
