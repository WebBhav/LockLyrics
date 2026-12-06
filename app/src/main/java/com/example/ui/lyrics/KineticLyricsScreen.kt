package com.example.ui.lyrics

import android.os.Build
import android.os.SystemClock
import android.text.format.DateFormat
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.example.data.media.PlaybackCapabilities
import com.example.data.settings.AppSettings
import com.example.domain.sync.SyncEngine
import com.example.domain.sync.SyncState
import com.example.domain.sync.TimedWord
import com.example.domain.sync.WordTimingDistributor
import com.example.ui.theme.OutfitFontFamily
import com.example.ui.theme.PlusJakartaFontFamily
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private const val OVERLAY_AUTO_HIDE_MS = 4_000L
private const val BLUR_IN_DURATION_MS = 220
private const val PREVIOUS_WORD_FADE_MS = 1_500L

private data class WordSlot(
    val lineIndex: Int,
    val wordIndex: Int,
    val text: String,
)

/**
 * Full-screen word-by-word lyrics experience shared by LockScreenLyricsActivity and in-app preview:
 * - Blurred album-art background with palette colors, slow drift, vignette + rotating edge glow
 * - Centered top clock band (small sans date + large light serif time, scaled smaller in landscape)
 * - Centered vertical axis in both portrait and landscape inside the lyric region below the clock:
 *   - Previous 2-3 words stacked directly above the current word, centered, fading out over ~1.5 s
 *   - ONE current word centered horizontally and vertically, 72-96 sp ExtraBold white with soft
 *     white bloom shadow, auto-shrunk to fit cleanly on one line with zero edge clipping
 *   - Quick scale + fade in with soft blur-in on Android 12+ (API 31+)
 */
@Composable
fun KineticLyricsScreen(
    syncState: SyncState,
    capabilities: PlaybackCapabilities,
    controlActions: LyricsControlActions,
    edgeGlowEnabled: Boolean,
    cornerRadiusDp: Float = AppSettings.DEFAULT_CORNER_RADIUS_DP,
    modifier: Modifier = Modifier,
    applySafeDrawingInsets: Boolean = true,
) {
    val nowPlaying = syncState.nowPlaying
    val paletteColors = rememberAlbumPaletteColors(nowPlaying.albumArt)

    // Tap-to-reveal overlay state (auto-hides after 4 s of inactivity)
    var controlsVisible by remember { mutableStateOf(false) }
    var interactionNonce by remember { mutableIntStateOf(0) }

    LaunchedEffect(controlsVisible, interactionNonce) {
        if (!controlsVisible) return@LaunchedEffect
        delay(OVERLAY_AUTO_HIDE_MS)
        controlsVisible = false
    }

    // Sub-frame live position interpolation while playing for crisp word transitions
    var liveEffectivePositionMs by remember { mutableLongStateOf(0L) }

    LaunchedEffect(
        nowPlaying.isPlaying,
        nowPlaying.positionMs,
        nowPlaying.lastPositionUpdateTime,
        nowPlaying.playbackSpeed,
        nowPlaying.durationMs,
        syncState.offsetMs,
    ) {
        if (!nowPlaying.hasTrack) {
            liveEffectivePositionMs = 0L
            return@LaunchedEffect
        }
        val initialPos = SyncEngine.estimatePositionMs(nowPlaying, SystemClock.elapsedRealtime())
        liveEffectivePositionMs = (initialPos + syncState.offsetMs).coerceAtLeast(0L)

        if (nowPlaying.isPlaying) {
            while (isActive) {
                withFrameMillis {
                    val est = SyncEngine.estimatePositionMs(nowPlaying, SystemClock.elapsedRealtime())
                    liveEffectivePositionMs = (est + syncState.offsetMs).coerceAtLeast(0L)
                }
            }
        }
    }

    val activeLineIndex = remember(syncState.lines, liveEffectivePositionMs) {
        if (syncState.lines.isNotEmpty()) {
            SyncEngine.findCurrentLineIndex(syncState.lines, liveEffectivePositionMs)
        } else {
            -1
        }
    }

    // SyncState.lines are already sanitized via LyricSanitizer in SyncEngine
    val timedWords = remember(syncState.lines, activeLineIndex, nowPlaying.durationMs) {
        val line = syncState.lines.getOrNull(activeLineIndex) ?: return@remember emptyList()
        val nextLineStart = syncState.lines.getOrNull(activeLineIndex + 1)?.timeMs
        val lineEnd = WordTimingDistributor.computeLineEndMs(
            lineText = line.text,
            lineStartMs = line.timeMs,
            nextLineStartMs = nextLineStart,
            trackDurationMs = nowPlaying.durationMs,
        )
        WordTimingDistributor.distributeWords(
            lineText = line.text,
            lineStartMs = line.timeMs,
            lineEndMs = lineEnd,
        )
    }

    val activeWordIndex = remember(timedWords, liveEffectivePositionMs) {
        WordTimingDistributor.findActiveWordIndex(timedWords, liveEffectivePositionMs)
    }

    val hasActiveSyncedWord = syncState.isSynced &&
        activeLineIndex >= 0 &&
        activeWordIndex in timedWords.indices
    val showPlainFallback = !syncState.isSynced && syncState.isPlainOnly && nowPlaying.hasTrack

    // Fade lyrics out smoothly during instrumental gaps while keeping the clock
    val lyricStageAlpha by animateFloatAsState(
        targetValue = if (hasActiveSyncedWord || showPlainFallback) 1f else 0f,
        animationSpec = tween(durationMillis = 520, easing = FastOutSlowInEasing),
        label = "instrumentalStageAlpha",
    )

    val currentWordSlot = if (hasActiveSyncedWord) {
        val word = timedWords[activeWordIndex]
        WordSlot(lineIndex = activeLineIndex, wordIndex = word.index, text = word.text)
    } else {
        null
    }

    val previousWords = if (hasActiveSyncedWord && activeWordIndex > 0) {
        val fromIdx = (activeWordIndex - 3).coerceAtLeast(0)
        timedWords.subList(fromIdx, activeWordIndex)
    } else {
        emptyList()
    }

    val tapInteractionSource = remember { MutableInteractionSource() }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .clickable(
                interactionSource = tapInteractionSource,
                indication = null,
                onClick = {
                    controlsVisible = !controlsVisible
                    if (controlsVisible) interactionNonce++
                },
            )
            .testTag("kinetic_lyrics_screen"),
    ) {
        val isLandscape = maxWidth > maxHeight

        // Layer 1: Blurred album art + Palette animated gradient + vignette
        KineticPaletteBackdrop(
            albumArt = nowPlaying.albumArt,
            paletteColors = paletteColors,
        )

        // Layer 2: Centered clock band + centered lyric area strictly below the clock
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
            // Region 1: Top centered clock band (smaller in landscape)
            LockScreenClockBand(
                isLandscape = isLandscape,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = if (isLandscape) 8.dp else 22.dp),
            )

            // Guaranteed separation so lyrics never overlap the clock
            Spacer(modifier = Modifier.height(16.dp))

            // Region 2: Centered lyric stage below the clock with generous edge padding
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(
                        horizontal = 24.dp,
                        vertical = if (isLandscape) 8.dp else 16.dp,
                    )
                    .graphicsLayer { alpha = lyricStageAlpha }
                    .testTag("lyric_region"),
                contentAlignment = Alignment.Center,
            ) {
                if (showPlainFallback) {
                    KineticPlainFallback(lines = syncState.plainLines)
                } else {
                    CenteredWordStage(
                        isLandscape = isLandscape,
                        lineIndex = activeLineIndex,
                        currentWord = currentWordSlot,
                        previousWords = previousWords,
                        liveEffectivePositionMs = liveEffectivePositionMs,
                        isPlaying = nowPlaying.isPlaying,
                    )
                }
            }
        }

        // Layer 3: Tap-to-reveal translucent controls (hidden by default)
        LyricsControlOverlay(
            visible = controlsVisible,
            syncState = syncState,
            capabilities = capabilities,
            actions = controlActions,
            onDismiss = { controlsVisible = false },
            onUserInteraction = { interactionNonce++ },
            applySafeDrawingInsets = applySafeDrawingInsets,
        )

        // Top layer: Full-screen physical-edge glow outside all padding and windowInsetsPadding
        EdgeFlashOverlay(
            enabled = edgeGlowEnabled,
            isPlaying = nowPlaying.isPlaying,
            lineTriggerKey = activeLineIndex,
            cornerRadiusDp = cornerRadiusDp,
            tintColor = paletteColors.tintWhite,
        )
    }
}

@Composable
private fun LockScreenClockBand(
    isLandscape: Boolean,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var currentTimeMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }

    // Refresh strictly at each minute rollover
    LaunchedEffect(Unit) {
        while (isActive) {
            val now = System.currentTimeMillis()
            currentTimeMillis = now
            val delayUntilNextMinute = 60_000L - (now % 60_000L) + 50L
            delay(delayUntilNextMinute)
        }
    }

    val is24Hour = remember(context, currentTimeMillis) {
        DateFormat.is24HourFormat(context)
    }
    val timeFormatter = remember(is24Hour) {
        SimpleDateFormat(if (is24Hour) "HH:mm" else "h:mm", Locale.getDefault())
    }
    val dateFormatter = remember {
        SimpleDateFormat("EEE d MMM", Locale.getDefault())
    }

    val dateSnapshot = remember(currentTimeMillis) { Date(currentTimeMillis) }
    val timeText = remember(currentTimeMillis, is24Hour) { timeFormatter.format(dateSnapshot) }
    val dateText = remember(currentTimeMillis) { dateFormatter.format(dateSnapshot) }

    val scale = if (isLandscape) 0.65f else 1.0f

    Column(
        modifier = modifier.testTag("kinetic_serif_clock"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(if (isLandscape) 0.dp else 2.dp),
    ) {
        // Small sans date
        Text(
            text = dateText,
            fontFamily = PlusJakartaFontFamily,
            fontWeight = FontWeight.Medium,
            fontSize = (15f * scale).sp,
            lineHeight = (19f * scale).sp,
            letterSpacing = 0.8.sp,
            color = Color.White.copy(alpha = 0.70f),
            textAlign = TextAlign.Center,
            maxLines = 1,
        )
        // Large light serif time
        Text(
            text = timeText,
            fontFamily = FontFamily.Serif,
            fontWeight = FontWeight.Light,
            fontSize = (64f * scale).sp,
            lineHeight = (68f * scale).sp,
            letterSpacing = 1.5.sp,
            color = Color.White.copy(alpha = 0.95f),
            textAlign = TextAlign.Center,
            maxLines = 1,
        )
    }
}

/**
 * Centered word-by-word layout shared by portrait and landscape:
 * - Balanced top & bottom weight(1f) bands keep the current word centered horizontally and
 *   vertically in the lyric area without jumping as previous words appear or fade out.
 * - Previous 2-3 words sit centered directly above the current word and fade out over ~1.5 s.
 * - Current word auto-shrinks to fit both width (88%) and vertical budget so nothing clips.
 */
@Composable
private fun CenteredWordStage(
    isLandscape: Boolean,
    lineIndex: Int,
    currentWord: WordSlot?,
    previousWords: List<TimedWord>,
    liveEffectivePositionMs: Long,
    isPlaying: Boolean,
) {
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .testTag("centered_word_stage"),
    ) {
        val availableWidthPx = constraints.maxWidth.toFloat()
        val maxHeightDp = maxHeight.value

        // Keep hero word huge (72-96 sp in portrait) while respecting short landscape viewports
        val maxHeroFontSp = if (isLandscape) {
            (maxHeightDp * 0.28f).coerceIn(52f, 84f)
        } else {
            (maxHeightDp * 0.24f).coerceIn(72f, 96f)
        }

        // In very short landscape viewports, show up to 2 previous words so top text never clips
        val maxPreviousWords = if (isLandscape && maxHeightDp < 240f) 2 else 3
        val visiblePreviousWords = if (previousWords.size > maxPreviousWords) {
            previousWords.takeLast(maxPreviousWords)
        } else {
            previousWords
        }

        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Top balanced band: previous 2-3 words stacked directly above the current word, centered
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.BottomCenter,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            start = 8.dp,
                            end = 8.dp,
                            bottom = if (isLandscape) 8.dp else 16.dp,
                        ),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(if (isLandscape) 2.dp else 6.dp),
                ) {
                    val pileCount = visiblePreviousWords.size
                    visiblePreviousWords.forEachIndexed { idx, timedWord ->
                        val recencyRank = pileCount - idx // 1 = newest, 2 = middle, 3 = oldest
                        key("${lineIndex}_${timedWord.index}") {
                            FadingPreviousWordItem(
                                word = timedWord,
                                recencyRank = recencyRank,
                                currentPositionMs = liveEffectivePositionMs,
                                isPlaying = isPlaying,
                                compact = isLandscape && maxHeightDp < 240f,
                            )
                        }
                    }
                }
            }

            // Center band: ONE current word centered on the same vertical axis
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (currentWord != null) {
                    key("${currentWord.lineIndex}_${currentWord.wordIndex}") {
                        SoftGlowCurrentWord(
                            text = currentWord.text,
                            availableWidthPx = availableWidthPx,
                            maxFontSizeSp = maxHeroFontSp,
                            minFontSizeSp = 22f,
                        )
                    }
                }
            }

            // Bottom balanced band keeps the current word vertically centered with clean lower clearance
            Spacer(modifier = Modifier.weight(1f))
        }
    }
}

@Composable
private fun SoftGlowCurrentWord(
    text: String,
    availableWidthPx: Float,
    maxFontSizeSp: Float,
    minFontSizeSp: Float,
) {
    val textMeasurer = rememberTextMeasurer()

    val baseStyle = remember {
        TextStyle(
            fontFamily = OutfitFontFamily,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = (-0.01).em,
            color = Color.White,
            shadow = Shadow(
                color = Color.White.copy(alpha = 0.55f),
                offset = Offset.Zero,
                blurRadius = 24f,
            ),
        )
    }

    // Measure once per word/width so single-line text + soft white glow always fit with zero edge clipping
    val fittedFontSize: TextUnit = remember(text, availableWidthPx, maxFontSizeSp, minFontSizeSp) {
        val targetWidthPx = (availableWidthPx * 0.88f).coerceAtLeast(32f)
        val probe = textMeasurer.measure(
            text = text,
            style = baseStyle.copy(fontSize = maxFontSizeSp.sp),
            maxLines = 1,
            softWrap = false,
            constraints = Constraints(maxWidth = Constraints.Infinity),
        )
        val measuredWidth = probe.size.width.toFloat()
        if (measuredWidth <= targetWidthPx || measuredWidth <= 1f) {
            maxFontSizeSp.sp
        } else {
            val scaledSp = (maxFontSizeSp * (targetWidthPx / measuredWidth))
                .coerceIn(minFontSizeSp, maxFontSizeSp)
            val verify = textMeasurer.measure(
                text = text,
                style = baseStyle.copy(fontSize = scaledSp.sp),
                maxLines = 1,
                softWrap = false,
                constraints = Constraints(maxWidth = Constraints.Infinity),
            )
            if (verify.size.width.toFloat() > targetWidthPx) {
                (scaledSp * (targetWidthPx / verify.size.width.toFloat()))
                    .coerceIn(minFontSizeSp, maxFontSizeSp)
                    .sp
            } else {
                scaledSp.sp
            }
        }
    }

    val blurDpAnim = remember { Animatable(16f) }
    val scaleAnim = remember { Animatable(0.90f) }
    val alphaAnim = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        launch {
            blurDpAnim.animateTo(
                targetValue = 0f,
                animationSpec = tween(
                    durationMillis = BLUR_IN_DURATION_MS,
                    easing = LinearOutSlowInEasing,
                ),
            )
        }
        launch {
            scaleAnim.animateTo(
                targetValue = 1f,
                animationSpec = spring(
                    dampingRatio = 0.78f,
                    stiffness = Spring.StiffnessMediumLow,
                ),
            )
        }
        launch {
            alphaAnim.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = BLUR_IN_DURATION_MS,
                    easing = LinearOutSlowInEasing,
                ),
            )
        }
    }

    val blurModifier = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && blurDpAnim.value > 0.1f) {
        Modifier.blur(
            radius = blurDpAnim.value.dp,
            edgeTreatment = BlurredEdgeTreatment.Unbounded,
        )
    } else {
        Modifier
    }

    Text(
        text = text,
        style = baseStyle.copy(
            fontSize = fittedFontSize,
            lineHeight = fittedFontSize * 1.14f,
            textAlign = TextAlign.Center,
        ),
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Visible,
        modifier = Modifier
            .padding(horizontal = 4.dp)
            .graphicsLayer {
                scaleX = scaleAnim.value
                scaleY = scaleAnim.value
                alpha = alphaAnim.value
            }
            .then(blurModifier)
            .testTag("kinetic_current_word"),
    )
}

@Composable
private fun FadingPreviousWordItem(
    word: TimedWord,
    recencyRank: Int,
    currentPositionMs: Long,
    isPlaying: Boolean,
    compact: Boolean,
) {
    val density = LocalDensity.current
    val targetBaseAlpha = when (recencyRank) {
        1 -> 0.55f
        2 -> 0.30f
        else -> 0.15f
    }
    val fontSizeSp = if (compact) {
        when (recencyRank) {
            1 -> 22.sp
            2 -> 20.sp
            else -> 18.sp
        }
    } else {
        when (recencyRank) {
            1 -> 26.sp
            2 -> 23.sp
            else -> 20.sp
        }
    }

    val initialElapsed = (currentPositionMs - word.endMs).coerceIn(0L, PREVIOUS_WORD_FADE_MS)
    val initialFraction = 1f - (initialElapsed.toFloat() / PREVIOUS_WORD_FADE_MS.toFloat())
    val alphaAnim = remember { Animatable(targetBaseAlpha * initialFraction) }

    val startRisePx = with(density) { 14.dp.toPx() }
    val settleY = remember { Animatable(if (recencyRank == 1) startRisePx else 0f) }

    LaunchedEffect(word.index) {
        settleY.animateTo(
            targetValue = 0f,
            animationSpec = spring(
                dampingRatio = 0.82f,
                stiffness = Spring.StiffnessMediumLow,
            ),
        )
    }

    LaunchedEffect(isPlaying, word.index, recencyRank) {
        if (alphaAnim.value > targetBaseAlpha) {
            alphaAnim.snapTo(targetBaseAlpha)
        }
        if (!isPlaying) return@LaunchedEffect
        val remainingMs = (PREVIOUS_WORD_FADE_MS - (currentPositionMs - word.endMs).coerceAtLeast(0L))
            .coerceAtLeast(0L)
            .toInt()
        if (remainingMs <= 0) {
            alphaAnim.snapTo(0f)
        } else {
            alphaAnim.animateTo(
                targetValue = 0f,
                animationSpec = tween(durationMillis = remainingMs, easing = LinearOutSlowInEasing),
            )
        }
    }

    Text(
        text = word.text,
        fontFamily = OutfitFontFamily,
        fontWeight = if (recencyRank == 1) FontWeight.SemiBold else FontWeight.Medium,
        fontSize = fontSizeSp,
        lineHeight = fontSizeSp * 1.18f,
        letterSpacing = (-0.01).em,
        color = Color.White,
        textAlign = TextAlign.Center,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                alpha = alphaAnim.value
                translationY = settleY.value
            }
            .testTag("kinetic_previous_word_${word.index}"),
    )
}

@Composable
private fun KineticPlainFallback(lines: List<String>) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        items(lines) { line ->
            Text(
                text = line,
                fontFamily = OutfitFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 22.sp,
                lineHeight = 30.sp,
                textAlign = TextAlign.Center,
                color = Color.White.copy(alpha = 0.86f),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        item { Spacer(modifier = Modifier.height(12.dp)) }
    }
}
