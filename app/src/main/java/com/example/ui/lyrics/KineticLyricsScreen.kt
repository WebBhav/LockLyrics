package com.example.ui.lyrics

import android.os.Build
import android.os.SystemClock
import android.text.format.DateFormat
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.example.R
import com.example.data.lyrics.LyricsResult
import com.example.data.media.PlaybackCapabilities
import com.example.data.settings.AppSettings
import com.example.data.settings.LyricsPage
import com.example.domain.lyrics.LyricLine
import com.example.domain.sync.SyncEngine
import com.example.domain.sync.SyncState
import com.example.domain.sync.TimedWord
import com.example.domain.sync.WordTimingDistributor
import com.example.ui.theme.OutfitFontFamily
import com.example.ui.theme.PlusJakartaFontFamily
import com.example.ui.theme.SpotifyDarkElevated
import com.example.ui.theme.SpotifyDarkSurface
import com.example.ui.theme.SpotifyDarkTextPrimary
import com.example.ui.theme.SpotifyDarkTextSecondary
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private const val OVERLAY_AUTO_HIDE_MS = 4_000L
private const val DEPTH_ADVANCE_DURATION_MS = 300
private const val ARRIVAL_DEPTH_DURATION_MS = 230
private const val ARRIVAL_SPRING_DAMPING_RATIO = 0.39f
private const val ARRIVAL_SPRING_STIFFNESS = 1550f
private const val EXIT_PAST_VIEWER_DURATION_MS = 240
private const val GAP_FADE_OUT_DURATION_MS = 260
private const val EXIT_SCALE_GAIN = 1.20f // 1.0 -> 2.2
private const val EXIT_TRANSLATE_Y_SCREEN_FRACTION = 0.12f
private const val EXIT_MAX_BLUR_DP = 14f
private const val EXIT_LEGACY_SCALE_Y_STRETCH = 0.45f

const val UPCOMING_MAX_GAP_MS = 4_000L
const val BASELINE_X_HEIGHT_FACTOR = 0.25f

data class WordSlot(
    val lineIndex: Int,
    val wordIndex: Int,
    val text: String,
)

data class TimelineWord(
    val globalIndex: Int,
    val lineIndex: Int,
    val wordIndex: Int,
    val text: String,
    val startMs: Long,
    val endMs: Long,
)

/**
 * Builds the flat, ordered word timeline for all non-instrumental lyric lines in a track so
 * 3D word lookahead seamlessly crosses line boundaries while preserving timestamps.
 */
fun buildWordTimeline(
    lines: List<LyricLine>,
    trackDurationMs: Long = 0L,
): List<TimelineWord> {
    if (lines.isEmpty()) return emptyList()
    val result = ArrayList<TimelineWord>(lines.size * 6)
    var globalIndex = 0
    for (lineIdx in lines.indices) {
        val line = lines[lineIdx]
        if (WordTimingDistributor.isInstrumentalLine(line.text)) continue
        if (line.words.isNotEmpty()) {
            val nextLineStart = lines.getOrNull(lineIdx + 1)?.timeMs
            line.words.forEachIndexed { wordIdx, realWord ->
                if (realWord.text.isNotBlank()) {
                    val safeStart = realWord.startMs.coerceAtLeast(0L)
                    val nextWordStart = line.words.getOrNull(wordIdx + 1)?.startMs
                    val safeEnd = if (realWord.endMs > safeStart) {
                        realWord.endMs
                    } else {
                        val fallback = safeStart + AutoCardSwitchPolicy.MISSING_WORD_DURATION_MS
                        when {
                            nextWordStart != null && nextWordStart > safeStart -> minOf(fallback, nextWordStart)
                            nextLineStart != null && nextLineStart > safeStart -> minOf(fallback, nextLineStart)
                            else -> fallback
                        }
                    }
                    result.add(
                        TimelineWord(
                            globalIndex = globalIndex++,
                            lineIndex = lineIdx,
                            wordIndex = wordIdx,
                            text = realWord.text,
                            startMs = safeStart,
                            endMs = safeEnd,
                        )
                    )
                }
            }
        } else {
            val nextLineStart = lines.getOrNull(lineIdx + 1)?.timeMs
            val lineEnd = WordTimingDistributor.computeLineEndMs(
                lineText = line.text,
                lineStartMs = line.timeMs,
                nextLineStartMs = nextLineStart,
                trackDurationMs = trackDurationMs,
            )
            val words = WordTimingDistributor.distributeWords(
                lineText = line.text,
                lineStartMs = line.timeMs,
                lineEndMs = lineEnd,
            )
            for (word in words) {
                result.add(
                    TimelineWord(
                        globalIndex = globalIndex++,
                        lineIndex = lineIdx,
                        wordIndex = word.index,
                        text = word.text,
                        startMs = word.startMs,
                        endMs = word.endMs,
                    )
                )
            }
        }
    }
    return result
}

/**
 * Resolves the index in [wordTimeline] to display at [positionMs] so lyrics never vanish
 * between words, at line endings, or during pauses/breaks:
 * - Returns the most recently started word (`startMs <= positionMs`).
 * - Before the very first word of a non-empty timeline, returns `0` so the opening words
 *   stand ready instead of fading in from an empty screen.
 * - Returns `-1` only when [wordTimeline] is empty.
 */
fun resolveCurrentTimelineIndex(
    wordTimeline: List<TimelineWord>,
    positionMs: Long,
): Int {
    if (wordTimeline.isEmpty()) return -1
    val idx = wordTimeline.indexOfLast { it.startMs <= positionMs }
    return if (idx >= 0) idx else 0
}

/**
 * Pure selector returning the currently active word at index 0 (depth 0) followed by up to
 * [upcomingCount] upcoming words from [wordTimeline].
 * - Continues seamlessly across consecutive lyric lines.
 * - Stops before any instrumental gap exceeding [maxGapMs] (default 4 s) or, when
 *   [stopAtSkippedLine] is true, any skipped instrumental marker line.
 * - Returns fewer words when fewer remain before the end of the song or a gap.
 */
fun visibleWords(
    currentIndex: Int,
    upcomingCount: Int,
    wordTimeline: List<TimelineWord>,
    maxGapMs: Long = UPCOMING_MAX_GAP_MS,
    stopAtSkippedLine: Boolean = true,
): List<TimelineWord> {
    if (currentIndex !in wordTimeline.indices) return emptyList()
    val safeUpcoming = upcomingCount.coerceAtLeast(0)
    val result = ArrayList<TimelineWord>(1 + safeUpcoming)
    result.add(wordTimeline[currentIndex])

    var previous = wordTimeline[currentIndex]
    for (step in 1..safeUpcoming) {
        val candidate = wordTimeline.getOrNull(currentIndex + step) ?: break
        val skippedLine = stopAtSkippedLine && candidate.lineIndex > previous.lineIndex + 1
        val gapMs = candidate.startMs - previous.endMs
        if (skippedLine || gapMs > maxGapMs) {
            break
        }
        result.add(candidate)
        previous = candidate
    }
    return result
}

/**
 * Selects the exact next cleaned word that will appear after the currently active word.
 * Kept for backwards compatibility with existing unit tests.
 */
fun selectNextWord(
    lines: List<LyricLine>,
    activeLineIndex: Int,
    activeTimedWords: List<TimedWord>,
    activeWordIndex: Int,
    trackDurationMs: Long = 0L,
): WordSlot? {
    if (activeLineIndex !in lines.indices) return null
    if (activeWordIndex !in activeTimedWords.indices) return null

    val nextInLine = activeTimedWords.getOrNull(activeWordIndex + 1)
    if (nextInLine != null) {
        return WordSlot(
            lineIndex = activeLineIndex,
            wordIndex = nextInLine.index,
            text = nextInLine.text,
        )
    }

    val nextLineIndex = activeLineIndex + 1
    val nextLine = lines.getOrNull(nextLineIndex) ?: return null

    val currentLine = lines[activeLineIndex]
    val gapBetweenLinesMs = nextLine.timeMs - currentLine.timeMs
    val gapAfterLastWordMs = nextLine.timeMs - activeTimedWords.last().endMs
    if (gapBetweenLinesMs > WordTimingDistributor.INSTRUMENTAL_GAP_THRESHOLD_MS || gapAfterLastWordMs > 0L) {
        return null
    }

    if (WordTimingDistributor.isInstrumentalLine(nextLine.text)) {
        return null
    }

    val lineAfterNextStart = lines.getOrNull(nextLineIndex + 1)?.timeMs
    val nextLineEnd = WordTimingDistributor.computeLineEndMs(
        lineText = nextLine.text,
        lineStartMs = nextLine.timeMs,
        nextLineStartMs = lineAfterNextStart,
        trackDurationMs = trackDurationMs,
    )
    val nextLineWords = WordTimingDistributor.distributeWords(
        lineText = nextLine.text,
        lineStartMs = nextLine.timeMs,
        lineEndMs = nextLineEnd,
    )
    val firstNextWord = nextLineWords.firstOrNull() ?: return null
    return WordSlot(
        lineIndex = nextLineIndex,
        wordIndex = firstNextWord.index,
        text = firstNextWord.text,
    )
}

private data class GlobalWord(
    val globalIndex: Int,
    val text: String,
)

private sealed interface FlowWordRole {
    data class Active(val depth: Int) : FlowWordRole
    data object ExitingPastViewer : FlowWordRole
    data object FadingOutGap : FlowWordRole
}

private enum class WordTransitionMode {
    ANIMATE,
    SNAP,
}

private data class FlowWordItem(
    val trackGeneration: Int,
    val globalWordIndex: Int,
    val text: String,
    val role: FlowWordRole,
    val transitionMode: WordTransitionMode,
    val enterStartDepth: Float,
    val snapToken: Int = 0,
)

private class TrackGenerationHolder {
    private var lastSignature: Pair<String, List<LyricLine>>? = null
    var generation: Int = 0
        private set

    fun resolve(songKey: String, lines: List<LyricLine>): Int {
        val signature = Pair(songKey, lines)
        if (lastSignature != signature) {
            lastSignature = signature
            generation++
        }
        return generation
    }
}

private class WordFlow3DReconciler {
    private var items: List<FlowWordItem> = emptyList()
    private var prevTrackGeneration: Int = -1
    private var prevOffsetMs: Int? = null
    private var prevCurrentGlobalIndex: Int? = null
    private var prevVisibleIndices: List<Int> = emptyList()
    private var snapCounter: Int = 0

    fun reconcile(
        trackGeneration: Int,
        offsetMs: Int,
        visibleWords: List<GlobalWord>,
        visibleSlotCount: Int,
    ): List<FlowWordItem> {
        val currentIdx = visibleWords.firstOrNull()?.globalIndex
        val visibleIndices = visibleWords.map { it.globalIndex }

        if (
            prevTrackGeneration == trackGeneration &&
            prevOffsetMs == offsetMs &&
            prevCurrentGlobalIndex == currentIdx &&
            prevVisibleIndices == visibleIndices
        ) {
            return items
        }

        val isInitialComposition = prevTrackGeneration == -1
        val trackChanged = !isInitialComposition && prevTrackGeneration != trackGeneration
        val offsetChanged = prevOffsetMs != null && prevOffsetMs != offsetMs
        val oldCurr = prevCurrentGlobalIndex
        val isWordJump = isInitialComposition || trackChanged || offsetChanged || (
            oldCurr != null &&
                currentIdx != null &&
                currentIdx != oldCurr &&
                currentIdx != oldCurr + 1
            )
        val returningFromGap = !isWordJump && oldCurr == null && currentIdx != null

        items = if (isWordJump) {
            snapCounter++
            val token = snapCounter
            visibleWords.mapIndexed { depthIdx, word ->
                FlowWordItem(
                    trackGeneration = trackGeneration,
                    globalWordIndex = word.globalIndex,
                    text = word.text,
                    role = FlowWordRole.Active(depth = depthIdx),
                    transitionMode = WordTransitionMode.SNAP,
                    enterStartDepth = depthIdx.toFloat(),
                    snapToken = token,
                )
            }
        } else {
            val activeIndices = HashSet<Int>(visibleWords.size).apply {
                for (w in visibleWords) add(w.globalIndex)
            }
            val existingByIndex = items
                .filter { it.trackGeneration == trackGeneration }
                .associateBy { it.globalWordIndex }

            val retainedLeaving = items.filter {
                it.trackGeneration == trackGeneration &&
                    (it.role == FlowWordRole.ExitingPastViewer || it.role == FlowWordRole.FadingOutGap) &&
                    it.globalWordIndex !in activeIndices
            }

            buildList {
                addAll(retainedLeaving)

                // Previously active words that are no longer visible either fly past the viewer
                // (depth 0 advancing to next word) or fade out together (instrumental gap / trim).
                for (prior in items) {
                    if (prior.trackGeneration != trackGeneration) continue
                    val priorRole = prior.role
                    if (priorRole !is FlowWordRole.Active) continue
                    if (prior.globalWordIndex in activeIndices) continue

                    val nextRole = if (currentIdx != null && priorRole.depth == 0) {
                        FlowWordRole.ExitingPastViewer
                    } else {
                        FlowWordRole.FadingOutGap
                    }
                    add(
                        prior.copy(
                            role = nextRole,
                            transitionMode = WordTransitionMode.ANIMATE,
                        )
                    )
                }

                // Active depth-ordered words: reuse existing element as ONE continuous element
                visibleWords.forEachIndexed { depthIdx, word ->
                    val prior = existingByIndex[word.globalIndex]
                    val targetRole = FlowWordRole.Active(depth = depthIdx)
                    val nextItem = if (prior != null && prior.role is FlowWordRole.Active) {
                        prior.copy(
                            text = word.text,
                            role = targetRole,
                            transitionMode = WordTransitionMode.ANIMATE,
                        )
                    } else {
                        val startDepth = if (returningFromGap) {
                            (depthIdx + 1.5f).coerceAtLeast(visibleSlotCount.toFloat())
                        } else {
                            maxOf(depthIdx + 1f, visibleSlotCount.toFloat())
                        }
                        FlowWordItem(
                            trackGeneration = trackGeneration,
                            globalWordIndex = word.globalIndex,
                            text = word.text,
                            role = targetRole,
                            transitionMode = WordTransitionMode.ANIMATE,
                            enterStartDepth = startDepth,
                        )
                    }
                    add(nextItem)
                }
            }
        }

        prevTrackGeneration = trackGeneration
        prevOffsetMs = offsetMs
        prevCurrentGlobalIndex = currentIdx
        prevVisibleIndices = visibleIndices
        return items
    }

    fun removeFinished(trackGeneration: Int, globalWordIndex: Int): Boolean {
        val filtered = items.filterNot {
            it.trackGeneration == trackGeneration &&
                it.globalWordIndex == globalWordIndex &&
                (it.role == FlowWordRole.ExitingPastViewer || it.role == FlowWordRole.FadingOutGap)
        }
        if (filtered.size == items.size) return false
        items = filtered
        return true
    }
}

/**
 * Full-screen 3D word-flow lyrics experience shared by LockScreenLyricsActivity and in-app preview:
 * - Blurred album-art background with palette colors, slow drift, vignette + rotating edge glow
 * - Portrait: clock at top center; vanishing point at `(laneCenterX, clockBottomY + 12 dp)`
 * - Landscape: equal left/right halves — clock centered in the left half, 3D lyrics in the right half
 * - Multiple bold white glowing words flying forward from the vanishing point along continuous depth `d`
 *   with deterministic horizontal lane stagger, 3D rotationX tilt, API 31+ depth-of-field blur,
 *   arrival spring punch, smooth 240 ms past-viewer exit, subtle 400 ms depth dust bursts, and
 *   high-pass tilt parallax.
 */
@Composable
fun KineticLyricsScreen(
    syncState: SyncState,
    capabilities: PlaybackCapabilities,
    controlActions: LyricsControlActions,
    edgeGlowEnabled: Boolean,
    cornerRadiusDp: Float = AppSettings.DEFAULT_CORNER_RADIUS_DP,
    wordsOnScreen: Int = AppSettings.DEFAULT_WORDS_ON_SCREEN,
    depthDustEnabled: Boolean = true,
    tiltParallaxEnabled: Boolean = true,
    modifier: Modifier = Modifier,
    applySafeDrawingInsets: Boolean = true,
    defaultPage: LyricsPage = LyricsPage.LYRICS,
    onDefaultPageChange: ((LyricsPage) -> Unit)? = null,
    breakMinMs: Long = AutoCardSwitchPolicy.DEFAULT_BREAK_MIN_MS,
    breakDiagnosticsEnabled: Boolean = false,
    constellationPageEnabled: Boolean = true,
    constellationTwinkleEnabled: Boolean = true,
) {
    val nowPlaying = syncState.nowPlaying
    val paletteColors = rememberAlbumPaletteColors(nowPlaying.albumArt)
    val tiltOffsetState = rememberTiltParallax(enabled = tiltParallaxEnabled)
    val latestDepthDustEnabled by rememberUpdatedState(depthDustEnabled)

    // Tap-to-reveal overlay state (auto-hides after 4 s of inactivity)
    var controlsVisible by remember { mutableStateOf(false) }
    var interactionNonce by remember { mutableIntStateOf(0) }
    var sliderInteracting by remember { mutableStateOf(false) }

    LaunchedEffect(controlsVisible, interactionNonce, sliderInteracting) {
        if (!controlsVisible || sliderInteracting) return@LaunchedEffect
        delay(OVERLAY_AUTO_HIDE_MS)
        controlsVisible = false
    }

    // Shared animation clock: sub-frame live position interpolation + 400 ms depth-dust burst progress
    var liveEffectivePositionMs by remember { mutableLongStateOf(0L) }
    var dustBurstStartElapsedMs by remember { mutableLongStateOf(0L) }
    var dustBurstProgress by remember { mutableFloatStateOf(1f) }
    var lastDustWordKey by remember { mutableIntStateOf(-1) }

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
            dustBurstStartElapsedMs = 0L
            dustBurstProgress = 1f
            return@LaunchedEffect
        }
        val initialPos = SyncEngine.estimatePositionMs(nowPlaying, SystemClock.elapsedRealtime())
        liveEffectivePositionMs = (initialPos + syncState.offsetMs).coerceAtLeast(0L)

        if (!nowPlaying.isPlaying) {
            // Nothing lingers while paused
            dustBurstProgress = 1f
            return@LaunchedEffect
        }

        while (isActive) {
            withFrameMillis {
                val nowElapsed = SystemClock.elapsedRealtime()
                val est = SyncEngine.estimatePositionMs(nowPlaying, nowElapsed)
                liveEffectivePositionMs = (est + syncState.offsetMs).coerceAtLeast(0L)

                val burstStart = dustBurstStartElapsedMs
                dustBurstProgress = if (latestDepthDustEnabled && burstStart > 0L) {
                    val elapsed = nowElapsed - burstStart
                    if (elapsed in 0L until DEPTH_DUST_DURATION_MS) {
                        (elapsed.toFloat() / DEPTH_DUST_DURATION_MS.toFloat()).coerceIn(0f, 1f)
                    } else {
                        1f
                    }
                } else {
                    1f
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
    val wordTimeline = remember(syncState.lines, nowPlaying.durationMs) {
        buildWordTimeline(syncState.lines, nowPlaying.durationMs)
    }

    // Track loading duration so fast cache hits never flash the music card
    var loadingStartElapsedMs by remember { mutableLongStateOf(0L) }
    var loadingElapsedMs by remember { mutableLongStateOf(0L) }
    LaunchedEffect(syncState.lyricsResult, syncState.songKey) {
        if (syncState.lyricsResult is LyricsResult.Loading) {
            loadingStartElapsedMs = SystemClock.elapsedRealtime()
            loadingElapsedMs = 0L
            while (isActive) {
                delay(150L)
                loadingElapsedMs = (SystemClock.elapsedRealtime() - loadingStartElapsedMs).coerceAtLeast(0L)
            }
        } else {
            loadingStartElapsedMs = 0L
            loadingElapsedMs = 0L
        }
    }

    val breakMemoryHolder = remember { BreakMemoryHolder() }
    val breakDecision = remember(
        nowPlaying.hasTrack,
        nowPlaying.isPlaying,
        syncState.songKey,
        syncState.offsetMs,
        syncState.lyricsResult,
        syncState.lines,
        liveEffectivePositionMs,
        activeLineIndex,
        loadingElapsedMs,
        breakMinMs,
    ) {
        AutoCardSwitchPolicy.breakState(
            hasTrack = nowPlaying.hasTrack,
            isPlaying = nowPlaying.isPlaying,
            songKey = syncState.songKey,
            offsetMs = syncState.offsetMs,
            lyricsResult = syncState.lyricsResult,
            lines = syncState.lines,
            effectivePositionMs = liveEffectivePositionMs,
            activeLineIndex = activeLineIndex,
            loadingElapsedMs = loadingElapsedMs,
            nowClockMs = SystemClock.elapsedRealtime(),
            breakMinMs = breakMinMs,
            memory = breakMemoryHolder.memory,
        )
    }
    SideEffect {
        breakMemoryHolder.memory = breakDecision.memory
    }

    val hasRealWordTiming = (syncState.lyricsResult as? LyricsResult.Synced)?.isWordTimingReal == true
    val pages = remember(hasRealWordTiming, constellationPageEnabled) {
        availableLyricsPages(
            hasRealWordTiming = hasRealWordTiming,
            constellationEnabled = constellationPageEnabled,
        )
    }
    var activePageKind by remember { mutableStateOf(defaultPage) }
    val initialPageIndex = remember { resolvePagerIndex(defaultPage, pages) }
    val pagerState = rememberPagerState(initialPage = initialPageIndex, pageCount = { pages.size })
    val latestOnDefaultPageChange by rememberUpdatedState(onDefaultPageChange)
    var indicatorVisible by remember { mutableStateOf(true) }
    var indicatorNonce by remember { mutableIntStateOf(0) }
    var previousPages by remember { mutableStateOf(pages) }

    LaunchedEffect(pages) {
        val hadConstellation = LyricsPage.CONSTELLATION in previousPages
        val hasConstellation = LyricsPage.CONSTELLATION in pages
        previousPages = pages

        val desiredIndex = resolvePagerIndex(activePageKind, pages)
        if (activePageKind == LyricsPage.CONSTELLATION && hadConstellation && !hasConstellation) {
            // Slide back to Lyrics once when the next song has no word timing or Constellation is turned off.
            pagerState.animateScrollToPage(desiredIndex)
            activePageKind = LyricsPage.LYRICS
        } else if (pagerState.currentPage != desiredIndex) {
            // Keep the user's chosen page by kind (not index) across 2 <-> 3 page changes.
            pagerState.scrollToPage(desiredIndex)
        }
    }

    LaunchedEffect(pagerState.currentPage) {
        indicatorVisible = true
        indicatorNonce++
    }

    LaunchedEffect(pagerState.settledPage, pagerState.isScrollInProgress) {
        if (pagerState.isScrollInProgress) return@LaunchedEffect
        val settledKind = pages.getOrNull(pagerState.settledPage) ?: return@LaunchedEffect
        val constellationDropped = activePageKind == LyricsPage.CONSTELLATION &&
            LyricsPage.CONSTELLATION !in pages
        if (settledKind != activePageKind && !constellationDropped) {
            activePageKind = settledKind
            latestOnDefaultPageChange?.invoke(settledKind)
        }
    }

    LaunchedEffect(indicatorNonce) {
        delay(2_200L)
        indicatorVisible = false
    }

    val showPlainFallback = !syncState.isSynced && syncState.isPlainOnly && nowPlaying.hasTrack
    val showRetryPrompt = !syncState.isSynced &&
        !syncState.isPlainOnly &&
        nowPlaying.hasTrack &&
        controlActions.onRetryLyrics != null &&
        (syncState.lyricsResult is LyricsResult.NotFound || syncState.lyricsResult is LyricsResult.Error)

    val currentTimelineIndex = remember(syncState.isSynced, wordTimeline, liveEffectivePositionMs) {
        if (!syncState.isSynced || wordTimeline.isEmpty()) {
            -1
        } else {
            resolveCurrentTimelineIndex(wordTimeline, liveEffectivePositionMs)
        }
    }

    // Track generation changes on song change or lyrics reload so keys never collide across tracks
    val trackGenerationHolder = remember { TrackGenerationHolder() }
    val trackGeneration = trackGenerationHolder.resolve(syncState.songKey, syncState.lines)

    val plainFallbackAlpha by animateFloatAsState(
        targetValue = if (showPlainFallback) 1f else 0f,
        animationSpec = tween(durationMillis = 420, easing = FastOutSlowInEasing),
        label = "plainFallbackAlpha",
    )

    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    val safeInsets = if (applySafeDrawingInsets) {
        WindowInsets.safeDrawing
    } else {
        WindowInsets(0, 0, 0, 0)
    }
    val insetLeftPx = safeInsets.getLeft(density, layoutDirection).toFloat()
    val insetTopPx = safeInsets.getTop(density).toFloat()
    val insetRightPx = safeInsets.getRight(density, layoutDirection).toFloat()
    val insetBottomPx = safeInsets.getBottom(density).toFloat()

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
        val layout = remember(
            constraints.maxWidth,
            constraints.maxHeight,
            density.density,
            density.fontScale,
            wordsOnScreen,
            insetLeftPx,
            insetTopPx,
            insetRightPx,
            insetBottomPx,
        ) {
            computeWordFlow3DLayout(
                windowWidthPx = constraints.maxWidth.toFloat(),
                windowHeightPx = constraints.maxHeight.toFloat(),
                density = density.density,
                requestedWordsOnScreen = wordsOnScreen,
                fontScale = density.fontScale,
                insetLeftPx = insetLeftPx,
                insetTopPx = insetTopPx,
                insetRightPx = insetRightPx,
                insetBottomPx = insetBottomPx,
            )
        }

        val visibleTimelineWords = remember(currentTimelineIndex, layout.visibleWordCount, wordTimeline) {
            visibleWords(
                currentIndex = currentTimelineIndex,
                upcomingCount = (layout.visibleWordCount - 1).coerceAtLeast(0),
                wordTimeline = wordTimeline,
                maxGapMs = Long.MAX_VALUE,
                stopAtSkippedLine = false,
            )
        }

        val visibleGlobalWords = remember(visibleTimelineWords) {
            visibleTimelineWords.map {
                GlobalWord(globalIndex = it.globalIndex, text = it.text)
            }
        }
        val currentGlobalIndex = visibleGlobalWords.firstOrNull()?.globalIndex ?: -1

        LaunchedEffect(
            trackGeneration,
            currentGlobalIndex,
            depthDustEnabled,
            nowPlaying.isPlaying,
            showPlainFallback,
            showRetryPrompt,
        ) {
            if (!depthDustEnabled || !nowPlaying.isPlaying || showPlainFallback || showRetryPrompt) {
                dustBurstStartElapsedMs = 0L
                dustBurstProgress = 1f
                if (currentGlobalIndex < 0) lastDustWordKey = -1
                return@LaunchedEffect
            }
            if (currentGlobalIndex >= 0 && currentGlobalIndex != lastDustWordKey) {
                lastDustWordKey = currentGlobalIndex
                dustBurstStartElapsedMs = SystemClock.elapsedRealtime()
                dustBurstProgress = 0.001f
            } else if (currentGlobalIndex < 0) {
                lastDustWordKey = -1
                dustBurstStartElapsedMs = 0L
                dustBurstProgress = 1f
            }
        }

        // Layer 1: Blurred album art + Palette animated gradient + vignette
        KineticPaletteBackdrop(
            albumArt = nowPlaying.albumArt,
            paletteColors = paletteColors,
        )

        // Layer 1.5 (behind words): Preallocated 14-particle depth dust bursts on word advances
        DepthDustOverlay(
            enabled = depthDustEnabled && !showPlainFallback && !showRetryPrompt,
            isPlaying = nowPlaying.isPlaying,
            burstProgress = dustBurstProgress,
            burstSeed = currentGlobalIndex,
            vanishingPointX = layout.vanishingPointX,
            vanishingPointY = layout.vanishingPointY,
            paletteTint = paletteColors.tintWhite,
        )

        // Layer 2: Clock positioned by portrait (top center) or landscape (left half center)
        Layout(
            content = {
                LockScreenClockBand(scale = layout.clockScale)
            },
            modifier = Modifier.fillMaxSize(),
        ) { measurables, boxConstraints ->
            val clockPlaceable = measurables[0].measure(
                Constraints(
                    minWidth = 0,
                    maxWidth = boxConstraints.maxWidth,
                    minHeight = 0,
                    maxHeight = boxConstraints.maxHeight,
                )
            )
            val clockX = (layout.clockCenterX - clockPlaceable.width * 0.5f).roundToInt()
            val clockY = if (layout.isLandscape) {
                (layout.clockCenterY - clockPlaceable.height * 0.5f).roundToInt()
            } else {
                layout.clockTopY.roundToInt()
            }
            layout(boxConstraints.maxWidth, boxConstraints.maxHeight) {
                clockPlaceable.placeRelative(clockX, clockY)
            }
        }

        val autoCardAlpha by animateFloatAsState(
            targetValue = if (breakDecision.shouldShowCard) 1f else 0f,
            animationSpec = if (breakDecision.isImmediate) {
                snap()
            } else {
                tween(durationMillis = 360, easing = FastOutSlowInEasing)
            },
            label = "autoCardAlpha",
        )
        val liveCardPosMs = (liveEffectivePositionMs - syncState.offsetMs).coerceAtLeast(0L)

        // Layer 3: Dynamic 2- or 3-page HorizontalPager:
        // Lyrics -> (Constellation, only for real WORD timing) -> Vinyl Music Card.
        // Respects landscape right-half bounds and disables swipe while controls/slider are active.
        val pagerLeftDp = with(density) { if (layout.isLandscape) layout.lyricAreaLeftPx.toDp() else 0.dp }
        val pagerTopDp = with(density) {
            if (layout.isLandscape) insetTopPx.toDp() else (layout.clockBottomY + 8f * density.density).toDp()
        }
        val pagerEndDp = with(density) { if (layout.isLandscape) insetRightPx.toDp() else 0.dp }
        val pagerBottomDp = with(density) { insetBottomPx.toDp() }
        val constellationAreaLeftPx = if (layout.isLandscape) layout.lyricAreaLeftPx else insetLeftPx
        val constellationAreaTopPx = if (layout.isLandscape) insetTopPx else (layout.clockBottomY + 8f * density.density)
        val constellationAreaRightPx = (layout.windowWidthPx - insetRightPx).coerceAtLeast(constellationAreaLeftPx + 1f)
        val constellationAreaBottomPx = (layout.windowHeightPx - insetBottomPx).coerceAtLeast(constellationAreaTopPx + 1f)

        Box(modifier = Modifier.fillMaxSize()) {
            HorizontalPager(
                state = pagerState,
                userScrollEnabled = !controlsVisible && !sliderInteracting,
                key = { idx -> pages.getOrNull(idx)?.name ?: idx.toString() },
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("lyrics_horizontal_pager"),
            ) { page ->
                val pageKind = pages.getOrNull(page) ?: LyricsPage.LYRICS
                when (pageKind) {
                    LyricsPage.LYRICS -> {
                    Box(modifier = Modifier.fillMaxSize()) {
                        // Underlying lyrics view fades ONLY while the music card is shown
                        val lyricsContentAlpha = if (breakDecision.shouldShowCard || autoCardAlpha > 0.01f) {
                            (1f - autoCardAlpha).coerceIn(0f, 1f)
                        } else {
                            1f
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer { alpha = lyricsContentAlpha },
                        ) {
                            when {
                                showPlainFallback -> {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .graphicsLayer { alpha = plainFallbackAlpha }
                                            .testTag("lyric_region"),
                                    ) {
                                        val topPadDp = with(density) {
                                            if (layout.isLandscape) {
                                                insetTopPx.toDp() + 16.dp
                                            } else {
                                                (layout.clockBottomY + 16f * density.density).toDp()
                                            }
                                        }
                                        val startPadDp = with(density) {
                                            if (layout.isLandscape) {
                                                layout.lyricAreaLeftPx.toDp() + 16.dp
                                            } else {
                                                insetLeftPx.toDp() + 24.dp
                                            }
                                        }
                                        val endPadDp = with(density) { insetRightPx.toDp() + 24.dp }
                                        val bottomPadDp = with(density) { insetBottomPx.toDp() + 16.dp }

                                        KineticPlainFallback(
                                            lines = syncState.plainLines,
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .padding(
                                                    start = startPadDp,
                                                    top = topPadDp,
                                                    end = endPadDp,
                                                    bottom = bottomPadDp,
                                                ),
                                        )
                                    }
                                }

                                showRetryPrompt -> {
                                    val retryAction = controlActions.onRetryLyrics
                                    Layout(
                                        content = {
                                            KineticRetryLyricsPrompt(
                                                lyricsResult = syncState.lyricsResult,
                                                onRetryLyrics = { retryAction.invoke() },
                                            )
                                        },
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .testTag("lyric_region"),
                                    ) { measurables, boxConstraints ->
                                        val maxW = layout.lyricFitWidthPx.roundToInt().coerceAtLeast(1)
                                        val placeable = measurables[0].measure(
                                            Constraints(
                                                minWidth = 0,
                                                maxWidth = maxW,
                                                minHeight = 0,
                                                maxHeight = boxConstraints.maxHeight,
                                            )
                                        )
                                        val x = (layout.laneCenterX - placeable.width * 0.5f).roundToInt()
                                        val y = (layout.restY - placeable.height * 0.5f).roundToInt()
                                        layout(boxConstraints.maxWidth, boxConstraints.maxHeight) {
                                            placeable.placeRelative(x, y)
                                        }
                                    }
                                }

                                else -> {
                                    WordFlow3DStage(
                                        trackGeneration = trackGeneration,
                                        offsetMs = syncState.offsetMs,
                                        isPlaying = nowPlaying.isPlaying,
                                        visibleWords = visibleGlobalWords,
                                        layout = layout,
                                        tiltOffsetState = tiltOffsetState,
                                    )
                                }
                            }
                        }

                        if (autoCardAlpha > 0.01f) {
                            MusicCard(
                                title = nowPlaying.title,
                                artist = nowPlaying.artist,
                                albumArt = nowPlaying.albumArt,
                                positionMs = liveCardPosMs,
                                durationMs = nowPlaying.durationMs,
                                isPlaying = nowPlaying.isPlaying,
                                lyricsResult = syncState.lyricsResult,
                                onRetryLyrics = controlActions.onRetryLyrics,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(
                                        start = pagerLeftDp,
                                        top = pagerTopDp,
                                        end = pagerEndDp,
                                        bottom = pagerBottomDp,
                                    )
                                    .graphicsLayer { alpha = autoCardAlpha },
                            )
                        }
                    }
                    }

                    LyricsPage.CONSTELLATION -> {
                        Box(modifier = Modifier.fillMaxSize()) {
                            val constellationAlpha = if (breakDecision.shouldShowCard || autoCardAlpha > 0.01f) {
                                (1f - autoCardAlpha).coerceIn(0f, 1f)
                            } else {
                                1f
                            }
                            ConstellationPage(
                                songKey = syncState.songKey,
                                offsetMs = syncState.offsetMs,
                                lines = syncState.lines,
                                effectivePositionMs = liveEffectivePositionMs,
                                isPlaying = nowPlaying.isPlaying,
                                isActivePage = pages.getOrNull(pagerState.currentPage) == LyricsPage.CONSTELLATION,
                                twinkleEnabled = constellationTwinkleEnabled,
                                tiltOffsetState = tiltOffsetState,
                                areaLeftPx = constellationAreaLeftPx,
                                areaTopPx = constellationAreaTopPx,
                                areaRightPx = constellationAreaRightPx,
                                areaBottomPx = constellationAreaBottomPx,
                                isLandscape = layout.isLandscape,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer { alpha = constellationAlpha },
                            )
                            if (autoCardAlpha > 0.01f) {
                                MusicCard(
                                    title = nowPlaying.title,
                                    artist = nowPlaying.artist,
                                    albumArt = nowPlaying.albumArt,
                                    positionMs = liveCardPosMs,
                                    durationMs = nowPlaying.durationMs,
                                    isPlaying = nowPlaying.isPlaying,
                                    lyricsResult = syncState.lyricsResult,
                                    onRetryLyrics = controlActions.onRetryLyrics,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(
                                            start = pagerLeftDp,
                                            top = pagerTopDp,
                                            end = pagerEndDp,
                                            bottom = pagerBottomDp,
                                        )
                                        .graphicsLayer { alpha = autoCardAlpha },
                                )
                            }
                        }
                    }

                    LyricsPage.MUSIC_CARD -> {
                    MusicCard(
                        title = nowPlaying.title,
                        artist = nowPlaying.artist,
                        albumArt = nowPlaying.albumArt,
                        positionMs = liveCardPosMs,
                        durationMs = nowPlaying.durationMs,
                        isPlaying = nowPlaying.isPlaying,
                        lyricsResult = syncState.lyricsResult,
                        onRetryLyrics = controlActions.onRetryLyrics,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(
                                start = pagerLeftDp,
                                top = pagerTopDp,
                                end = pagerEndDp,
                                bottom = pagerBottomDp,
                            ),
                    )
                    }
                }
            }

            // Brief subtle pager indicator centered inside the active lyric area
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(
                        start = pagerLeftDp,
                        end = pagerEndDp,
                        bottom = pagerBottomDp + 14.dp,
                    ),
                contentAlignment = Alignment.BottomCenter,
            ) {
                LyricsPageIndicator(
                    currentPage = pagerState.currentPage.coerceIn(0, (pages.size - 1).coerceAtLeast(0)),
                    pageCount = pages.size,
                    visible = indicatorVisible && !controlsVisible,
                    contentDesc = stringResource(R.string.cd_lyrics_page_indicator, pagerState.currentPage + 1, pages.size),
                )
            }
        }

        // Layer 4: Tap-to-reveal translucent controls (hidden by default)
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

        // Optional Break diagnostics overlay (Settings → Advanced, off by default)
        if (breakDiagnosticsEnabled) {
            val diagTopDp = with(density) { insetTopPx.toDp() + 8.dp }
            val diagStartDp = with(density) { insetLeftPx.toDp() + 12.dp }
            BreakDiagnosticsOverlay(
                gapMs = breakDecision.currentGapMs,
                thresholdMs = breakDecision.thresholdMs,
                decisionLabel = breakDecision.decisionLabel,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = diagStartDp, top = diagTopDp)
                    .zIndex(20f),
            )
        }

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

private class BreakMemoryHolder {
    var memory: BreakMemory = BreakMemory()
}

@Composable
private fun BreakDiagnosticsOverlay(
    gapMs: Long,
    thresholdMs: Long,
    decisionLabel: String,
    modifier: Modifier = Modifier,
) {
    val gapSec = String.format(Locale.US, "%.1fs", gapMs / 1000f)
    val threshSec = String.format(Locale.US, "%.0fs", thresholdMs / 1000f)
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = Color.Black.copy(alpha = 0.72f),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.18f)),
        modifier = modifier.testTag("break_diagnostics_overlay"),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = "Break · gap $gapSec / $threshSec",
                color = Color.White,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                fontFamily = PlusJakartaFontFamily,
            )
            Text(
                text = decisionLabel,
                color = Color.White.copy(alpha = 0.80f),
                fontSize = 10.sp,
                fontFamily = PlusJakartaFontFamily,
            )
        }
    }
}

@Composable
private fun KineticRetryLyricsPrompt(
    lyricsResult: LyricsResult,
    onRetryLyrics: () -> Unit,
) {
    val message = when (lyricsResult) {
        is LyricsResult.NotFound -> {
            if (lyricsResult.instrumental) {
                stringResource(R.string.lyrics_status_instrumental)
            } else {
                stringResource(R.string.lyrics_not_found_title)
            }
        }
        is LyricsResult.Error -> lyricsResult.message
        else -> ""
    }

    val retryInteractionSource = remember { MutableInteractionSource() }
    val retryPressed by retryInteractionSource.collectIsPressedAsState()

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (message.isNotBlank()) {
            Text(
                text = message,
                fontFamily = PlusJakartaFontFamily,
                fontWeight = FontWeight.Medium,
                fontSize = 14.sp,
                color = SpotifyDarkTextSecondary,
                textAlign = TextAlign.Center,
            )
        }
        Surface(
            onClick = onRetryLyrics,
            interactionSource = retryInteractionSource,
            shape = CircleShape,
            color = if (retryPressed) SpotifyDarkElevated else SpotifyDarkSurface.copy(alpha = 0.94f),
            border = BorderStroke(1.dp, SpotifyDarkTextPrimary.copy(alpha = 0.72f)),
            shadowElevation = 0.dp,
            modifier = Modifier
                .height(48.dp)
                .testTag("kinetic_retry_lyrics_button"),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = null,
                    tint = SpotifyDarkTextPrimary,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.action_retry_lyrics),
                    fontFamily = PlusJakartaFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp,
                    color = SpotifyDarkTextPrimary,
                )
            }
        }
    }
}

@Composable
private fun LockScreenClockBand(
    scale: Float,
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

    Column(
        modifier = modifier.testTag("kinetic_serif_clock"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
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
 * Manages the active set of 3D word elements keyed by `(trackGeneration, globalWordIndex)` so each
 * word is ONE continuous element flowing along continuous depth `d` from the vanishing point
 * toward the viewer (`far -> ... -> 2 -> 1 -> 0 -> exit past viewer`).
 */
@Composable
private fun WordFlow3DStage(
    trackGeneration: Int,
    offsetMs: Int,
    isPlaying: Boolean,
    visibleWords: List<GlobalWord>,
    layout: WordFlow3DLayoutMetrics,
    tiltOffsetState: State<Offset>,
) {
    val reconciler = remember { WordFlow3DReconciler() }
    var removalTick by remember { mutableIntStateOf(0) }
    @Suppress("UNUSED_VARIABLE")
    val observedTick = removalTick

    val stageItems = reconciler.reconcile(
        trackGeneration = trackGeneration,
        offsetMs = offsetMs,
        visibleWords = visibleWords,
        visibleSlotCount = layout.visibleWordCount,
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .testTag("lyric_region"),
    ) {
        for (item in stageItems) {
            val zOrder = when (val role = item.role) {
                is FlowWordRole.Active -> 10f - role.depth.toFloat()
                FlowWordRole.FadingOutGap -> 5f
                FlowWordRole.ExitingPastViewer -> 20f
            }
            key(item.trackGeneration, item.globalWordIndex) {
                WordFlow3DElement(
                    item = item,
                    isPlaying = isPlaying,
                    layout = layout,
                    tiltOffsetState = tiltOffsetState,
                    modifier = Modifier.zIndex(zOrder),
                    onExitFinished = { finishedGen, finishedGlobalIndex ->
                        if (reconciler.removeFinished(finishedGen, finishedGlobalIndex)) {
                            removalTick++
                        }
                    },
                )
            }
        }
    }
}

/**
 * Renders ONE word once at its fitted big ExtraBold white glowing size, and projects its continuous
 * depth `d`, horizontal lane stagger, perspective scale, arrival spring punch (`d=1 -> d=0`),
 * rotationX tilt (`-10 deg * min(d, 1)`), alpha, API 31+ depth-of-field blur, `+40%` nearest-word
 * glow boost, tilt parallax, and 240 ms past-viewer exit purely through `graphicsLayer` with zero
 * text re-layout during animation.
 */
@Composable
private fun WordFlow3DElement(
    item: FlowWordItem,
    isPlaying: Boolean,
    layout: WordFlow3DLayoutMetrics,
    tiltOffsetState: State<Offset>,
    onExitFinished: (trackGeneration: Int, globalWordIndex: Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val densityValue = density.density
    val maxParallaxPx = with(density) { TILT_PARALLAX_MAX_DP.dp.toPx() }

    val baseGlowStyle = remember {
        TextStyle(
            fontFamily = OutfitFontFamily,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = (-0.01).em,
            color = Color.White,
            platformStyle = PlatformTextStyle(includeFontPadding = false),
            lineHeightStyle = LineHeightStyle(
                alignment = LineHeightStyle.Alignment.Center,
                trim = LineHeightStyle.Trim.Both,
            ),
            shadow = Shadow(
                color = Color.White.copy(alpha = 0.55f),
                offset = Offset.Zero,
                blurRadius = 24f,
            ),
        )
    }

    // ~40% stronger glow halo reserved for the nearest word (d = 0)
    val nearBoostGlowStyle = remember {
        baseGlowStyle.copy(
            shadow = Shadow(
                color = Color.White.copy(alpha = 0.78f),
                offset = Offset.Zero,
                blurRadius = 34f,
            ),
        )
    }

    // Measure once per word + width budget so single-line text fits inside 90% of the lyric area
    val fittedBigSp: Float = remember(item.text, layout.lyricFitWidthPx, layout.bigFontSp) {
        val maxSp = layout.bigFontSp
        val minSp = EMERGENCY_MIN_FONT_3D_SP
        val targetWidthPx = layout.lyricFitWidthPx.coerceAtLeast(32f)
        val probe = textMeasurer.measure(
            text = item.text,
            style = baseGlowStyle.copy(fontSize = maxSp.sp),
            maxLines = 1,
            softWrap = false,
            constraints = Constraints(maxWidth = Constraints.Infinity),
        )
        val firstFit = computeFittedWordFontSp(
            measuredWidthAtMaxSpPx = probe.size.width.toFloat(),
            fitWidthPx = targetWidthPx,
            maxFontSp = maxSp,
            minFontSp = minSp,
        )
        if (firstFit >= maxSp) {
            maxSp
        } else {
            val verify = textMeasurer.measure(
                text = item.text,
                style = baseGlowStyle.copy(fontSize = firstFit.sp),
                maxLines = 1,
                softWrap = false,
                constraints = Constraints(maxWidth = Constraints.Infinity),
            )
            computeFittedWordFontSp(
                measuredWidthAtMaxSpPx = verify.size.width.toFloat(),
                fitWidthPx = targetWidthPx,
                maxFontSp = firstFit,
                minFontSp = minSp,
            )
        }
    }

    val wordStyle = remember(fittedBigSp) {
        baseGlowStyle.copy(
            fontSize = fittedBigSp.sp,
            lineHeight = (fittedBigSp * LYRIC_3D_LINE_HEIGHT_MULTIPLIER).sp,
            textAlign = TextAlign.Center,
        )
    }

    val nearBoostWordStyle = remember(fittedBigSp) {
        nearBoostGlowStyle.copy(
            fontSize = fittedBigSp.sp,
            lineHeight = (fittedBigSp * LYRIC_3D_LINE_HEIGHT_MULTIPLIER).sp,
            textAlign = TextAlign.Center,
        )
    }

    val initialDepth = when (val role = item.role) {
        is FlowWordRole.Active -> {
            if (item.transitionMode == WordTransitionMode.SNAP) {
                role.depth.toFloat()
            } else {
                item.enterStartDepth
            }
        }
        FlowWordRole.ExitingPastViewer -> 0f
        FlowWordRole.FadingOutGap -> 0f
    }

    val depthAnim = remember { Animatable(initialDepth) }
    val arrivalScaleAnim = remember { Animatable(1f) }
    var useArrivalSpring by remember { mutableStateOf(false) }
    var arrivalPunchInitialized by remember { mutableStateOf(false) }
    val startFullyOpaque = item.transitionMode == WordTransitionMode.SNAP ||
        (item.role is FlowWordRole.Active && item.role.depth <= 1)
    val enterFadeAnim = remember {
        Animatable(if (startFullyOpaque) 1f else 0f)
    }
    val exitProgressAnim = remember { Animatable(0f) }
    val gapFadeAnim = remember { Animatable(1f) }

    var latestOnExitFinished by remember { mutableStateOf(onExitFinished) }
    SideEffect { latestOnExitFinished = onExitFinished }

    LaunchedEffect(item.role, item.snapToken, isPlaying) {
        when (val role = item.role) {
            is FlowWordRole.Active -> {
                val targetDepth = role.depth.toFloat()
                if (item.transitionMode == WordTransitionMode.SNAP) {
                    useArrivalSpring = false
                    arrivalPunchInitialized = false
                    arrivalScaleAnim.snapTo(1f)
                    depthAnim.snapTo(targetDepth)
                    enterFadeAnim.snapTo(1f)
                    exitProgressAnim.snapTo(0f)
                    gapFadeAnim.snapTo(1f)
                    return@LaunchedEffect
                }
                if (role.depth != 0) {
                    useArrivalSpring = false
                    arrivalPunchInitialized = false
                    arrivalScaleAnim.snapTo(1f)
                }
                // Pause freezes in-flight motion; resume continues smoothly from current depth
                if (!isPlaying) return@LaunchedEffect

                val depthDelta = abs(depthAnim.value - targetDepth)
                val fadeDelta = abs(1f - enterFadeAnim.value)

                val shouldRunArrivalPunch = role.depth == 0 && (
                    (!arrivalPunchInitialized && depthAnim.value > 0.20f) ||
                        (arrivalPunchInitialized && useArrivalSpring && abs(arrivalScaleAnim.value - 1f) > 0.002f)
                    )

                if (shouldRunArrivalPunch) {
                    if (!arrivalPunchInitialized) {
                        arrivalPunchInitialized = true
                        useArrivalSpring = true
                        arrivalScaleAnim.snapTo(depthScale(depthAnim.value))
                    }
                    val arrivalDepthDuration = (ARRIVAL_DEPTH_DURATION_MS * depthDelta.coerceIn(0f, 1f))
                        .roundToInt()
                        .coerceIn(16, ARRIVAL_DEPTH_DURATION_MS)
                    coroutineScope {
                        if (depthDelta > 0.001f) {
                            launch {
                                depthAnim.animateTo(
                                    targetValue = 0f,
                                    animationSpec = tween(
                                        durationMillis = arrivalDepthDuration,
                                        easing = FastOutSlowInEasing,
                                    ),
                                )
                            }
                        } else {
                            depthAnim.snapTo(0f)
                        }
                        launch {
                            arrivalScaleAnim.animateTo(
                                targetValue = 1f,
                                animationSpec = spring(
                                    dampingRatio = ARRIVAL_SPRING_DAMPING_RATIO,
                                    stiffness = ARRIVAL_SPRING_STIFFNESS,
                                ),
                            )
                            useArrivalSpring = false
                        }
                        if (fadeDelta > 0.001f) {
                            launch {
                                enterFadeAnim.animateTo(
                                    targetValue = 1f,
                                    animationSpec = tween(
                                        durationMillis = arrivalDepthDuration,
                                        easing = FastOutSlowInEasing,
                                    ),
                                )
                            }
                        } else {
                            enterFadeAnim.snapTo(1f)
                        }
                    }
                } else {
                    val stepFraction = maxOf(depthDelta.coerceIn(0f, 1f), fadeDelta.coerceIn(0f, 1f))
                    val durationMs = (DEPTH_ADVANCE_DURATION_MS * stepFraction)
                        .roundToInt()
                        .coerceIn(16, DEPTH_ADVANCE_DURATION_MS)

                    coroutineScope {
                        if (depthDelta > 0.001f) {
                            launch {
                                depthAnim.animateTo(
                                    targetValue = targetDepth,
                                    animationSpec = tween(
                                        durationMillis = durationMs,
                                        easing = FastOutSlowInEasing,
                                    ),
                                )
                            }
                        } else {
                            depthAnim.snapTo(targetDepth)
                        }
                        if (fadeDelta > 0.001f) {
                            launch {
                                enterFadeAnim.animateTo(
                                    targetValue = 1f,
                                    animationSpec = tween(
                                        durationMillis = durationMs,
                                        easing = FastOutSlowInEasing,
                                    ),
                                )
                            }
                        } else {
                            enterFadeAnim.snapTo(1f)
                        }
                    }
                }
            }

            FlowWordRole.ExitingPastViewer -> {
                useArrivalSpring = false
                arrivalPunchInitialized = false
                arrivalScaleAnim.snapTo(1f)
                if (!isPlaying) return@LaunchedEffect
                val remaining = (1f - exitProgressAnim.value).coerceIn(0f, 1f)
                val durationMs = (EXIT_PAST_VIEWER_DURATION_MS * remaining)
                    .roundToInt()
                    .coerceAtLeast(16)
                exitProgressAnim.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(
                        durationMillis = durationMs,
                        easing = FastOutSlowInEasing,
                    ),
                )
                latestOnExitFinished(item.trackGeneration, item.globalWordIndex)
            }

            FlowWordRole.FadingOutGap -> {
                useArrivalSpring = false
                arrivalPunchInitialized = false
                arrivalScaleAnim.snapTo(1f)
                if (!isPlaying) return@LaunchedEffect
                val remaining = gapFadeAnim.value.coerceIn(0f, 1f)
                val durationMs = (GAP_FADE_OUT_DURATION_MS * remaining)
                    .roundToInt()
                    .coerceAtLeast(16)
                gapFadeAnim.animateTo(
                    targetValue = 0f,
                    animationSpec = tween(
                        durationMillis = durationMs,
                        easing = LinearOutSlowInEasing,
                    ),
                )
                latestOnExitFinished(item.trackGeneration, item.globalWordIndex)
            }
        }
    }

    val tag = when (val role = item.role) {
        is FlowWordRole.Active -> {
            if (role.depth == 0) "kinetic_current_word" else "kinetic_depth_word_${role.depth}"
        }
        FlowWordRole.ExitingPastViewer -> "kinetic_exiting_word"
        FlowWordRole.FadingOutGap -> "kinetic_fading_word"
    }

    // API 31+ ONLY: depth-of-field blur (0..3 dp by depth) OR vertical smear blur up to 14 dp on exit
    val blurModifier = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        if (item.role == FlowWordRole.ExitingPastViewer) {
            val exitBlurDp = (EXIT_MAX_BLUR_DP * exitProgressAnim.value).coerceIn(0f, EXIT_MAX_BLUR_DP)
            if (exitBlurDp > 0.05f) {
                Modifier.blur(
                    radiusX = 0.dp,
                    radiusY = exitBlurDp.dp,
                    edgeTreatment = BlurredEdgeTreatment.Unbounded,
                )
            } else {
                Modifier
            }
        } else {
            val dofBlurDp = depthBlurDp(depthAnim.value)
            if (dofBlurDp > 0.05f) {
                Modifier.blur(
                    radius = dofBlurDp.dp,
                    edgeTreatment = BlurredEdgeTreatment.Unbounded,
                )
            } else {
                Modifier
            }
        }
    } else {
        Modifier
    }

    Layout(
        content = {
            Text(
                text = item.text,
                style = wordStyle,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Visible,
                modifier = blurModifier,
            )
            Text(
                text = item.text,
                style = nearBoostWordStyle,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Visible,
                modifier = blurModifier,
            )
        },
        modifier = modifier
            .fillMaxSize()
            .testTag(tag),
    ) { measurables, boxConstraints ->
        val unbounded = Constraints(
            minWidth = 0,
            maxWidth = Constraints.Infinity,
            minHeight = 0,
            maxHeight = Constraints.Infinity,
        )
        val basePlaceable = measurables[0].measure(unbounded)
        val boostPlaceable = measurables[1].measure(unbounded)

        val widthPx = basePlaceable.width
        val heightPx = basePlaceable.height
        val baselinePx = basePlaceable[FirstBaseline].let {
            if (it != AlignmentLine.Unspecified) it.toFloat() else heightPx * 0.78f
        }
        val pivotY = if (heightPx > 0) {
            (baselinePx / heightPx.toFloat()).coerceIn(0f, 1f)
        } else {
            0.5f
        }

        // Anchor unscaled word baseline at restBaselineY, horizontally centered at laneCenterX
        val placeX = (layout.laneCenterX - widthPx * 0.5f).roundToInt()
        val placeY = (layout.restBaselineY - baselinePx).roundToInt()

        layout(boxConstraints.maxWidth, boxConstraints.maxHeight) {
            fun GraphicsLayerScope.applyWord3DTransform(isBoostLayer: Boolean) {
                val d = depthAnim.value
                val enterFade = enterFadeAnim.value
                val exitP = exitProgressAnim.value
                val gapFade = gapFadeAnim.value
                val tilt = tiltOffsetState.value

                val proj = projectWord3D(
                    wordIndex = item.globalWordIndex,
                    depth = d,
                    laneCenterX = layout.laneCenterX,
                    vanishingPointY = layout.vanishingPointY,
                    restY = layout.restY,
                    lyricAreaWidthPx = layout.lyricAreaWidthPx,
                    unscaledWordWidthPx = widthPx.toFloat(),
                    bigFontSizePx = layout.bigFontSizePx,
                )

                val parallaxDepthFactor = (d / (MAX_WORDS_ON_SCREEN_3D - 1).toFloat()).coerceIn(0f, 1f)
                val parallaxX = tilt.x * maxParallaxPx * parallaxDepthFactor
                val parallaxY = tilt.y * maxParallaxPx * parallaxDepthFactor

                val baseTx = (proj.centerX - layout.laneCenterX) + parallaxX
                val baseTy = (proj.baselineY - layout.restBaselineY) + parallaxY

                val nearBoostWeight = (1f - d).coerceIn(0f, 1f)
                val baseScale = if (useArrivalSpring && exitP <= 0.0001f) {
                    arrivalScaleAnim.value
                } else {
                    proj.scale
                }

                val totalAlpha: Float
                if (exitP > 0.0001f) {
                    val exitScale = 1f + EXIT_SCALE_GAIN * exitP
                    val legacyStretchY = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        1f
                    } else {
                        1f + EXIT_LEGACY_SCALE_Y_STRETCH * exitP
                    }
                    scaleX = baseScale * exitScale
                    scaleY = baseScale * exitScale * legacyStretchY
                    translationX = baseTx
                    translationY = baseTy + (layout.windowHeightPx * EXIT_TRANSLATE_Y_SCREEN_FRACTION * exitP)
                    totalAlpha = (proj.alpha * enterFade * gapFade * (1f - exitP)).coerceIn(0f, 1f)
                } else {
                    scaleX = baseScale
                    scaleY = baseScale
                    translationX = baseTx
                    translationY = baseTy
                    totalAlpha = (proj.alpha * enterFade * gapFade).coerceIn(0f, 1f)
                }

                alpha = if (isBoostLayer) {
                    (totalAlpha * nearBoostWeight).coerceIn(0f, 1f)
                } else {
                    totalAlpha
                }

                rotationX = proj.rotationXDeg
                cameraDistance = CAMERA_DISTANCE_DENSITY_MULTIPLIER * densityValue
                transformOrigin = TransformOrigin(pivotFractionX = 0.5f, pivotFractionY = pivotY)
            }

            basePlaceable.placeWithLayer(placeX, placeY) {
                applyWord3DTransform(isBoostLayer = false)
            }
            boostPlaceable.placeWithLayer(placeX, placeY) {
                applyWord3DTransform(isBoostLayer = true)
            }
        }
    }
}

@Composable
private fun KineticPlainFallback(
    lines: List<String>,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        modifier = modifier,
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
