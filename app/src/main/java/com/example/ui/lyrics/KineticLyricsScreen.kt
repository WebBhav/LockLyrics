package com.example.ui.lyrics

import android.os.SystemClock
import android.text.format.DateFormat
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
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
import com.example.data.media.PlaybackCapabilities
import com.example.data.settings.AppSettings
import com.example.domain.lyrics.LyricLine
import com.example.domain.sync.SyncEngine
import com.example.domain.sync.SyncState
import com.example.domain.sync.TimedWord
import com.example.domain.sync.WordTimingDistributor
import com.example.ui.theme.OutfitFontFamily
import com.example.ui.theme.PlusJakartaFontFamily
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private const val OVERLAY_AUTO_HIDE_MS = 4_000L
private const val PROMOTE_DURATION_MS = 300
private const val CURRENT_FADE_IN_MS = 260
private const val NEXT_WORD_FADE_IN_MS = 200
private const val EXIT_FADE_MS = 150
private const val EXIT_DRIFT_DP = 12f
private const val NEXT_WORD_ALPHA = 0.45f

const val SMALL_NEXT_WORD_SP = 24f
const val NEXT_SLOT_GAP_DP = 20f
const val LYRIC_LINE_HEIGHT_MULTIPLIER = 1.08f
const val BASELINE_X_HEIGHT_FACTOR = 0.25f

data class WordSlot(
    val lineIndex: Int,
    val wordIndex: Int,
    val text: String,
)

data class KineticLayoutMetrics(
    val isLandscape: Boolean,
    val lyricCenterX: Float,
    val lyricCenterY: Float,
    val currentBaselineY: Float,
    val nextSlotCenterY: Float,
    val nextSlotBaselineY: Float,
    val clockCenterX: Float,
    val clockCenterY: Float,
    val clockTopY: Float,
    val clockScale: Float,
    val lyricAvailableWidthPx: Float,
    val lyricFitWidthPx: Float,
    val maxBigFontSp: Float,
    val maxBigFontSizePx: Float,
    val smallFontSp: Float,
    val smallFontSizePx: Float,
)

/**
 * Pure scale helper returning the `graphicsLayer` scale used when a word rendered at [fittedBigSp]
 * is displayed in the small NEXT slot (`smallSp / fittedBigSp`), so every word in the NEXT slot
 * appears at the exact same small display size.
 */
fun computeNextSlotScale(
    smallSp: Float,
    fittedBigSp: Float,
): Float {
    if (smallSp <= 0f || fittedBigSp <= 0f) return 1f
    return (smallSp / fittedBigSp).coerceIn(0.1f, 1f)
}

/**
 * Pure layout calculator for both portrait and landscape full-window dimensions:
 * - Portrait: current word centered at 50% width & 50% full window height, fixed baseline anchor
 *   `centerY + 0.25 * maxBigFontSizePx`, fixed next-word slot above at
 *   `currentLineHeight / 2 + 20 dp + smallLineHeight / 2`, clock at top center shrinking when
 *   needed so it never overlaps the next-word slot.
 * - Landscape: inset-padded width split into two equal halves; clock centered horizontally &
 *   vertically in the left half, lyrics centered horizontally in the right half on the same
 *   full-height vertical midline, shrink-to-fit width = 90% of the right half.
 */
fun computeKineticLayout(
    windowWidthPx: Float,
    windowHeightPx: Float,
    density: Float,
    fontScale: Float = 1f,
    insetLeftPx: Float = 0f,
    insetTopPx: Float = 0f,
    insetRightPx: Float = 0f,
    insetBottomPx: Float = 0f,
): KineticLayoutMetrics {
    val safeW = windowWidthPx.coerceAtLeast(1f)
    val safeH = windowHeightPx.coerceAtLeast(1f)
    val safeDensity = density.coerceAtLeast(0.5f)
    val spToPx = safeDensity * fontScale.coerceAtLeast(0.5f)
    val isLandscape = safeW > safeH

    val heightDp = safeH / safeDensity
    val smallFontSp = SMALL_NEXT_WORD_SP
    val smallFontSizePx = smallFontSp * spToPx
    val smallLineHeightPx = smallFontSizePx * LYRIC_LINE_HEIGHT_MULTIPLIER
    val gapPx = NEXT_SLOT_GAP_DP * safeDensity

    // Natural unscaled clock dimensions (date ~19 sp + 2 dp gap + serif time ~68 sp)
    val naturalClockHeightPx = (19f + 68f) * spToPx + 2f * safeDensity
    val naturalClockWidthPx = 200f * spToPx

    if (!isLandscape) {
        val lyricCenterX = safeW * 0.5f
        val lyricCenterY = safeH * 0.5f

        val halfSafeWidth = minOf(
            (lyricCenterX - insetLeftPx).coerceAtLeast(1f),
            (safeW - insetRightPx - lyricCenterX).coerceAtLeast(1f),
        )
        val lyricAvailableWidthPx = halfSafeWidth * 2f
        val lyricFitWidthPx = lyricAvailableWidthPx * 0.90f

        val maxBigFontSp = (heightDp * 0.11f).coerceIn(72f, 96f)
        val maxBigFontSizePx = maxBigFontSp * spToPx
        val maxBigLineHeightPx = maxBigFontSizePx * LYRIC_LINE_HEIGHT_MULTIPLIER

        val currentBaselineY = lyricCenterY + BASELINE_X_HEIGHT_FACTOR * maxBigFontSizePx
        val nextSlotOffsetPx = (maxBigLineHeightPx * 0.5f) + gapPx + (smallLineHeightPx * 0.5f)
        val nextSlotCenterY = lyricCenterY - nextSlotOffsetPx
        val nextSlotBaselineY = nextSlotCenterY + BASELINE_X_HEIGHT_FACTOR * smallFontSizePx

        // Keep clock at top center; shrink clock rather than moving the word on short screens
        val nextSlotTopY = nextSlotCenterY - (smallLineHeightPx * 0.5f)
        val clearancePx = 16f * safeDensity
        val preferredClockTopY = insetTopPx + 18f * safeDensity
        val maxClockBottomY = (nextSlotTopY - clearancePx).coerceAtLeast(insetTopPx + 24f * safeDensity)
        val clockTopY = preferredClockTopY.coerceAtMost(
            (maxClockBottomY - 36f * safeDensity).coerceAtLeast(insetTopPx)
        )
        val availableClockHeightPx = (maxClockBottomY - clockTopY).coerceAtLeast(24f * safeDensity)
        val clockScale = (availableClockHeightPx / naturalClockHeightPx).coerceIn(0.40f, 1.0f)
        val clockCenterY = clockTopY + (naturalClockHeightPx * clockScale * 0.5f)

        return KineticLayoutMetrics(
            isLandscape = false,
            lyricCenterX = lyricCenterX,
            lyricCenterY = lyricCenterY,
            currentBaselineY = currentBaselineY,
            nextSlotCenterY = nextSlotCenterY,
            nextSlotBaselineY = nextSlotBaselineY,
            clockCenterX = safeW * 0.5f,
            clockCenterY = clockCenterY,
            clockTopY = clockTopY,
            clockScale = clockScale,
            lyricAvailableWidthPx = lyricAvailableWidthPx,
            lyricFitWidthPx = lyricFitWidthPx,
            maxBigFontSp = maxBigFontSp,
            maxBigFontSizePx = maxBigFontSizePx,
            smallFontSp = smallFontSp,
            smallFontSizePx = smallFontSizePx,
        )
    } else {
        // Landscape: split inset-padded content area into two equal halves on the same midline
        val safeLeft = insetLeftPx.coerceIn(0f, safeW * 0.4f)
        val safeRight = (safeW - insetRightPx).coerceIn(safeLeft + 2f, safeW)
        val halfWidth = (safeRight - safeLeft) * 0.5f

        val clockCenterX = safeLeft + halfWidth * 0.5f
        val lyricCenterX = safeLeft + halfWidth * 1.5f
        val midlineY = safeH * 0.5f

        val lyricAvailableWidthPx = halfWidth
        val lyricFitWidthPx = halfWidth * 0.90f

        val topSpaceAboveMidlinePx = (midlineY - insetTopPx - 8f * safeDensity)
            .coerceAtLeast(48f * safeDensity)
        val maxLineHeightFromTop = ((topSpaceAboveMidlinePx - gapPx - smallLineHeightPx) * 2f)
            .coerceAtLeast(36f * spToPx)
        val maxSpFromTop = maxLineHeightFromTop / (LYRIC_LINE_HEIGHT_MULTIPLIER * spToPx)
        val maxBigFontSp = (heightDp * 0.22f)
            .coerceIn(56f, 88f)
            .coerceAtMost(maxSpFromTop.coerceAtLeast(36f))
        val maxBigFontSizePx = maxBigFontSp * spToPx
        val maxBigLineHeightPx = maxBigFontSizePx * LYRIC_LINE_HEIGHT_MULTIPLIER

        val currentBaselineY = midlineY + BASELINE_X_HEIGHT_FACTOR * maxBigFontSizePx
        val nextSlotOffsetPx = (maxBigLineHeightPx * 0.5f) + gapPx + (smallLineHeightPx * 0.5f)
        val nextSlotCenterY = midlineY - nextSlotOffsetPx
        val nextSlotBaselineY = nextSlotCenterY + BASELINE_X_HEIGHT_FACTOR * smallFontSizePx

        val safeVerticalH = (safeH - insetTopPx - insetBottomPx).coerceAtLeast(48f * safeDensity)
        val scaleByWidth = (halfWidth * 0.85f) / naturalClockWidthPx
        val scaleByHeight = (safeVerticalH * 0.70f) / naturalClockHeightPx
        val clockScale = minOf(scaleByWidth, scaleByHeight).coerceIn(0.45f, 1.0f)
        val clockTopY = midlineY - (naturalClockHeightPx * clockScale * 0.5f)

        return KineticLayoutMetrics(
            isLandscape = true,
            lyricCenterX = lyricCenterX,
            lyricCenterY = midlineY,
            currentBaselineY = currentBaselineY,
            nextSlotCenterY = nextSlotCenterY,
            nextSlotBaselineY = nextSlotBaselineY,
            clockCenterX = clockCenterX,
            clockCenterY = midlineY,
            clockTopY = clockTopY,
            clockScale = clockScale,
            lyricAvailableWidthPx = lyricAvailableWidthPx,
            lyricFitWidthPx = lyricFitWidthPx,
            maxBigFontSp = maxBigFontSp,
            maxBigFontSizePx = maxBigFontSizePx,
            smallFontSp = smallFontSp,
            smallFontSizePx = smallFontSizePx,
        )
    }
}

/**
 * Selects the exact next cleaned word that will appear after the currently active word:
 * - Middle of a line: the next word in [activeTimedWords].
 * - Last word of a line: the first cleaned word of the immediately following lyric line,
 *   unless an instrumental gap or instrumental marker line separates them.
 * - End of song, instrumental gap, or inactive state: returns `null`.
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

    // Middle of the current line: next cleaned word in the same line
    val nextInLine = activeTimedWords.getOrNull(activeWordIndex + 1)
    if (nextInLine != null) {
        return WordSlot(
            lineIndex = activeLineIndex,
            wordIndex = nextInLine.index,
            text = nextInLine.text,
        )
    }

    // Last word of the current line: look ahead to the next line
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

private fun computeLineGlobalWordOffsets(lines: List<LyricLine>): IntArray {
    val offsets = IntArray(lines.size)
    var running = 0
    for (i in lines.indices) {
        offsets[i] = running
        val text = lines[i].text
        if (!WordTimingDistributor.isInstrumentalLine(text)) {
            running += WordTimingDistributor.distributeWords(
                lineText = text,
                lineStartMs = 0L,
                lineEndMs = 1_000L,
            ).size
        }
    }
    return offsets
}

private data class GlobalWord(
    val globalIndex: Int,
    val text: String,
)

private enum class WordSlotRole {
    NEXT,
    CURRENT,
    GONE,
}

private enum class WordTransitionMode {
    ANIMATE,
    SNAP,
}

private data class StageWordItem(
    val trackGeneration: Int,
    val globalWordIndex: Int,
    val text: String,
    val role: WordSlotRole,
    val transitionMode: WordTransitionMode,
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

private class StageReconciler {
    private var items: List<StageWordItem> = emptyList()
    private var prevTrackGeneration: Int = -1
    private var prevCurrentGlobalIndex: Int? = null
    private var prevNextGlobalIndex: Int? = null
    private var snapCounter: Int = 0

    fun reconcile(
        trackGeneration: Int,
        currentWord: GlobalWord?,
        nextWord: GlobalWord?,
    ): List<StageWordItem> {
        val currentIdx = currentWord?.globalIndex
        val nextIdx = nextWord?.globalIndex

        if (
            prevTrackGeneration == trackGeneration &&
            prevCurrentGlobalIndex == currentIdx &&
            prevNextGlobalIndex == nextIdx
        ) {
            return items
        }

        val trackChanged = prevTrackGeneration != -1 && prevTrackGeneration != trackGeneration
        val oldCurr = prevCurrentGlobalIndex
        val isWordJump = trackChanged || (
            oldCurr != null &&
                currentIdx != null &&
                currentIdx != oldCurr &&
                currentIdx != oldCurr + 1
            )

        items = if (isWordJump) {
            snapCounter++
            val token = snapCounter
            buildList {
                if (currentWord != null) {
                    add(
                        StageWordItem(
                            trackGeneration = trackGeneration,
                            globalWordIndex = currentWord.globalIndex,
                            text = currentWord.text,
                            role = WordSlotRole.CURRENT,
                            transitionMode = WordTransitionMode.SNAP,
                            snapToken = token,
                        )
                    )
                }
                if (nextWord != null && nextWord.globalIndex != currentWord?.globalIndex) {
                    add(
                        StageWordItem(
                            trackGeneration = trackGeneration,
                            globalWordIndex = nextWord.globalIndex,
                            text = nextWord.text,
                            role = WordSlotRole.NEXT,
                            transitionMode = WordTransitionMode.SNAP,
                            snapToken = token,
                        )
                    )
                }
            }
        } else {
            val retainedGone = items.filter {
                it.trackGeneration == trackGeneration &&
                    it.role == WordSlotRole.GONE &&
                    it.globalWordIndex != currentIdx &&
                    it.globalWordIndex != nextIdx
            }
            val existingCurrent = items.find {
                it.trackGeneration == trackGeneration && it.role == WordSlotRole.CURRENT
            }
            val existingNext = items.find {
                it.trackGeneration == trackGeneration && it.role == WordSlotRole.NEXT
            }

            buildList {
                addAll(retainedGone)

                // Old current word becomes GONE if current word changed or a gap started
                if (existingCurrent != null && existingCurrent.globalWordIndex != currentIdx) {
                    add(
                        existingCurrent.copy(
                            role = WordSlotRole.GONE,
                            transitionMode = WordTransitionMode.ANIMATE,
                        )
                    )
                }

                // Current word: reuse existing CURRENT or promote existing NEXT as ONE element
                if (currentWord != null) {
                    val reused = when {
                        existingCurrent?.globalWordIndex == currentWord.globalIndex -> {
                            existingCurrent.copy(text = currentWord.text)
                        }
                        existingNext?.globalWordIndex == currentWord.globalIndex -> {
                            existingNext.copy(
                                text = currentWord.text,
                                role = WordSlotRole.CURRENT,
                                transitionMode = WordTransitionMode.ANIMATE,
                            )
                        }
                        else -> {
                            // First word after start or instrumental gap: fade in directly at CURRENT
                            StageWordItem(
                                trackGeneration = trackGeneration,
                                globalWordIndex = currentWord.globalIndex,
                                text = currentWord.text,
                                role = WordSlotRole.CURRENT,
                                transitionMode = WordTransitionMode.ANIMATE,
                            )
                        }
                    }
                    add(reused)
                }

                // Next word: reuse if unchanged, otherwise fade in smoothly in the NEXT slot
                if (nextWord != null && nextWord.globalIndex != currentWord?.globalIndex) {
                    val reusedNext = if (existingNext?.globalWordIndex == nextWord.globalIndex) {
                        existingNext.copy(text = nextWord.text)
                    } else {
                        StageWordItem(
                            trackGeneration = trackGeneration,
                            globalWordIndex = nextWord.globalIndex,
                            text = nextWord.text,
                            role = WordSlotRole.NEXT,
                            transitionMode = WordTransitionMode.ANIMATE,
                        )
                    }
                    add(reusedNext)
                }
            }
        }

        prevTrackGeneration = trackGeneration
        prevCurrentGlobalIndex = currentIdx
        prevNextGlobalIndex = nextIdx
        return items
    }

    fun removeGone(trackGeneration: Int, globalWordIndex: Int): Boolean {
        val filtered = items.filterNot {
            it.trackGeneration == trackGeneration &&
                it.globalWordIndex == globalWordIndex &&
                it.role == WordSlotRole.GONE
        }
        if (filtered.size == items.size) return false
        items = filtered
        return true
    }
}

/**
 * Full-screen word-by-word lyrics experience shared by LockScreenLyricsActivity and in-app preview:
 * - Blurred album-art background with palette colors, slow drift, vignette + rotating edge glow
 * - Portrait: clock at top center (shrinking if screen is short); current word centered at 50% of
 *   the full window height on a fixed baseline anchor; single next word above at a fixed offset
 * - Landscape: equal left/right halves on the same full-height midline — clock in the left half,
 *   lyrics in the right half (shrink-to-fit = 90% of right half)
 * - Continuous single-element word transitions keyed by global word index (no blur-in, zero
 *   text re-layout during animation, instant snap on seek/skip/offset jumps)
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
    val lineGlobalOffsets = remember(syncState.lines) {
        computeLineGlobalWordOffsets(syncState.lines)
    }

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

    val currentWordSlot = if (hasActiveSyncedWord) {
        val word = timedWords[activeWordIndex]
        WordSlot(lineIndex = activeLineIndex, wordIndex = word.index, text = word.text)
    } else {
        null
    }

    val nextWordSlot = remember(
        syncState.lines,
        activeLineIndex,
        timedWords,
        activeWordIndex,
        nowPlaying.durationMs,
        hasActiveSyncedWord,
    ) {
        if (!hasActiveSyncedWord) {
            null
        } else {
            selectNextWord(
                lines = syncState.lines,
                activeLineIndex = activeLineIndex,
                activeTimedWords = timedWords,
                activeWordIndex = activeWordIndex,
                trackDurationMs = nowPlaying.durationMs,
            )
        }
    }

    val currentGlobalWord = currentWordSlot?.let { slot ->
        val base = lineGlobalOffsets.getOrNull(slot.lineIndex) ?: 0
        GlobalWord(globalIndex = base + slot.wordIndex, text = slot.text)
    }
    val nextGlobalWord = nextWordSlot?.let { slot ->
        val base = lineGlobalOffsets.getOrNull(slot.lineIndex) ?: 0
        GlobalWord(globalIndex = base + slot.wordIndex, text = slot.text)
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
            insetLeftPx,
            insetTopPx,
            insetRightPx,
            insetBottomPx,
        ) {
            computeKineticLayout(
                windowWidthPx = constraints.maxWidth.toFloat(),
                windowHeightPx = constraints.maxHeight.toFloat(),
                density = density.density,
                fontScale = density.fontScale,
                insetLeftPx = insetLeftPx,
                insetTopPx = insetTopPx,
                insetRightPx = insetRightPx,
                insetBottomPx = insetBottomPx,
            )
        }

        // Layer 1: Blurred album art + Palette animated gradient + vignette
        KineticPaletteBackdrop(
            albumArt = nowPlaying.albumArt,
            paletteColors = paletteColors,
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

        // Layer 3: Continuous word stage (never re-created on rotation) or plain lyrics fallback
        if (showPlainFallback) {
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
                        (layout.clockCenterY + 56f * density.density).toDp()
                    }
                }
                val startPadDp = with(density) {
                    if (layout.isLandscape) {
                        (layout.lyricCenterX - layout.lyricAvailableWidthPx * 0.5f).toDp() + 16.dp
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
        } else {
            ContinuousWordStage(
                trackGeneration = trackGeneration,
                currentWord = currentGlobalWord,
                nextWord = nextGlobalWord,
                layout = layout,
            )
        }

        // Layer 4: Tap-to-reveal translucent controls (hidden by default)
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
 * Manages the active set of word elements keyed by `(trackGeneration, globalWordIndex)` so each
 * word is ONE continuous element that moves from NEXT -> CURRENT -> GONE without recreation.
 * Snaps cleanly when seeking, skipping, or changing offset by more than one word.
 */
@Composable
private fun ContinuousWordStage(
    trackGeneration: Int,
    currentWord: GlobalWord?,
    nextWord: GlobalWord?,
    layout: KineticLayoutMetrics,
) {
    val reconciler = remember { StageReconciler() }
    var removalTick by remember { mutableIntStateOf(0) }
    @Suppress("UNUSED_VARIABLE")
    val observedTick = removalTick

    val stageItems = reconciler.reconcile(
        trackGeneration = trackGeneration,
        currentWord = currentWord,
        nextWord = nextWord,
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .testTag("lyric_region"),
    ) {
        for (item in stageItems) {
            key(item.trackGeneration, item.globalWordIndex) {
                ContinuousWordElement(
                    item = item,
                    layout = layout,
                    onGoneFinished = { finishedGen, finishedGlobalIndex ->
                        if (reconciler.removeGone(finishedGen, finishedGlobalIndex)) {
                            removalTick++
                        }
                    },
                )
            }
        }
    }
}

/**
 * Renders ONE lyric word at its fitted big size (with `includeFontPadding = false` and
 * `LineHeightStyle(Alignment.Center, Trim.Both)`) anchored by its typographic baseline, and drives
 * slot position, scale, alpha, and glow strength purely via `graphicsLayer` so text is never
 * re-laid-out during animation.
 */
@Composable
private fun ContinuousWordElement(
    item: StageWordItem,
    layout: KineticLayoutMetrics,
    onGoneFinished: (trackGeneration: Int, globalWordIndex: Int) -> Unit,
) {
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val exitDriftTargetPx = with(density) { EXIT_DRIFT_DP.dp.toPx() }

    val baseCrispStyle = remember {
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
        )
    }

    // Measure once per word + width budget so single-line text fits inside 90% width
    val fittedBigSp: Float = remember(item.text, layout.lyricFitWidthPx, layout.maxBigFontSp) {
        val maxSp = layout.maxBigFontSp
        val minSp = 22f
        val targetWidthPx = layout.lyricFitWidthPx.coerceAtLeast(32f)
        val probe = textMeasurer.measure(
            text = item.text,
            style = baseCrispStyle.copy(fontSize = maxSp.sp),
            maxLines = 1,
            softWrap = false,
            constraints = Constraints(maxWidth = Constraints.Infinity),
        )
        val measuredWidth = probe.size.width.toFloat()
        if (measuredWidth <= targetWidthPx || measuredWidth <= 1f) {
            maxSp
        } else {
            val scaledSp = (maxSp * (targetWidthPx / measuredWidth)).coerceIn(minSp, maxSp)
            val verify = textMeasurer.measure(
                text = item.text,
                style = baseCrispStyle.copy(fontSize = scaledSp.sp),
                maxLines = 1,
                softWrap = false,
                constraints = Constraints(maxWidth = Constraints.Infinity),
            )
            if (verify.size.width.toFloat() > targetWidthPx) {
                (scaledSp * (targetWidthPx / verify.size.width.toFloat())).coerceIn(minSp, maxSp)
            } else {
                scaledSp
            }
        }
    }

    val crispStyle = remember(fittedBigSp) {
        baseCrispStyle.copy(
            fontSize = fittedBigSp.sp,
            lineHeight = (fittedBigSp * LYRIC_LINE_HEIGHT_MULTIPLIER).sp,
            textAlign = TextAlign.Center,
        )
    }

    val glowStyle = remember(crispStyle) {
        crispStyle.copy(
            shadow = Shadow(
                color = Color.White.copy(alpha = 0.55f),
                offset = Offset.Zero,
                blurRadius = 24f,
            ),
        )
    }

    val nextScale = computeNextSlotScale(
        smallSp = layout.smallFontSp,
        fittedBigSp = fittedBigSp,
    )

    // Initial state on first composition of this word element
    val promotionProgress = remember {
        Animatable(if (item.role == WordSlotRole.CURRENT) 1f else 0f)
    }
    val alphaAnim = remember {
        Animatable(
            when {
                item.transitionMode == WordTransitionMode.SNAP && item.role == WordSlotRole.CURRENT -> 1f
                item.transitionMode == WordTransitionMode.SNAP && item.role == WordSlotRole.NEXT -> NEXT_WORD_ALPHA
                else -> 0f
            }
        )
    }
    val glowAnim = remember {
        Animatable(
            if (item.transitionMode == WordTransitionMode.SNAP && item.role == WordSlotRole.CURRENT) 1f else 0f
        )
    }
    val exitDriftPx = remember { Animatable(0f) }

    // Keep latest callback without restarting LaunchedEffect
    var latestOnGoneFinished by remember { mutableStateOf(onGoneFinished) }
    SideEffect { latestOnGoneFinished = onGoneFinished }

    LaunchedEffect(item.role, item.snapToken) {
        when (item.role) {
            WordSlotRole.NEXT -> {
                if (item.transitionMode == WordTransitionMode.SNAP) {
                    promotionProgress.snapTo(0f)
                    glowAnim.snapTo(0f)
                    exitDriftPx.snapTo(0f)
                    alphaAnim.snapTo(NEXT_WORD_ALPHA)
                } else {
                    promotionProgress.snapTo(0f)
                    glowAnim.snapTo(0f)
                    exitDriftPx.snapTo(0f)
                    alphaAnim.animateTo(
                        targetValue = NEXT_WORD_ALPHA,
                        animationSpec = tween(
                            durationMillis = NEXT_WORD_FADE_IN_MS,
                            easing = LinearOutSlowInEasing,
                        ),
                    )
                }
            }

            WordSlotRole.CURRENT -> {
                if (item.transitionMode == WordTransitionMode.SNAP) {
                    promotionProgress.snapTo(1f)
                    glowAnim.snapTo(1f)
                    exitDriftPx.snapTo(0f)
                    alphaAnim.snapTo(1f)
                } else if (promotionProgress.value < 0.99f) {
                    // Promote smoothly from NEXT slot -> CURRENT slot (no overshoot, sharp text)
                    exitDriftPx.snapTo(0f)
                    coroutineScope {
                        launch {
                            promotionProgress.animateTo(
                                targetValue = 1f,
                                animationSpec = tween(
                                    durationMillis = PROMOTE_DURATION_MS,
                                    easing = FastOutSlowInEasing,
                                ),
                            )
                        }
                        launch {
                            glowAnim.animateTo(
                                targetValue = 1f,
                                animationSpec = tween(
                                    durationMillis = PROMOTE_DURATION_MS,
                                    easing = FastOutSlowInEasing,
                                ),
                            )
                        }
                        launch {
                            alphaAnim.animateTo(
                                targetValue = 1f,
                                animationSpec = tween(
                                    durationMillis = PROMOTE_DURATION_MS,
                                    easing = FastOutSlowInEasing,
                                ),
                            )
                        }
                    }
                } else {
                    // First word after song start or instrumental gap: fade in directly at CURRENT
                    exitDriftPx.snapTo(0f)
                    coroutineScope {
                        launch {
                            alphaAnim.animateTo(
                                targetValue = 1f,
                                animationSpec = tween(
                                    durationMillis = CURRENT_FADE_IN_MS,
                                    easing = FastOutSlowInEasing,
                                ),
                            )
                        }
                        launch {
                            glowAnim.animateTo(
                                targetValue = 1f,
                                animationSpec = tween(
                                    durationMillis = CURRENT_FADE_IN_MS,
                                    easing = FastOutSlowInEasing,
                                ),
                            )
                        }
                    }
                }
            }

            WordSlotRole.GONE -> {
                coroutineScope {
                    if (promotionProgress.value < 0.99f) {
                        launch {
                            promotionProgress.animateTo(
                                targetValue = 1f,
                                animationSpec = tween(
                                    durationMillis = EXIT_FADE_MS,
                                    easing = LinearOutSlowInEasing,
                                ),
                            )
                        }
                    }
                    launch {
                        alphaAnim.animateTo(
                            targetValue = 0f,
                            animationSpec = tween(
                                durationMillis = EXIT_FADE_MS,
                                easing = LinearOutSlowInEasing,
                            ),
                        )
                    }
                    launch {
                        exitDriftPx.animateTo(
                            targetValue = -exitDriftTargetPx,
                            animationSpec = tween(
                                durationMillis = EXIT_FADE_MS,
                                easing = LinearOutSlowInEasing,
                            ),
                        )
                    }
                }
                latestOnGoneFinished(item.trackGeneration, item.globalWordIndex)
            }
        }
    }

    val tag = when (item.role) {
        WordSlotRole.CURRENT -> "kinetic_current_word"
        WordSlotRole.NEXT -> "kinetic_next_word"
        WordSlotRole.GONE -> "kinetic_exiting_word"
    }

    Layout(
        content = {
            // Back layer: soft white bloom shadow driven purely by glowAnim * alphaAnim
            Text(
                text = item.text,
                style = glowStyle,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Visible,
                modifier = Modifier.graphicsLayer {
                    alpha = alphaAnim.value * glowAnim.value
                },
            )
            // Front layer: crisp glyph with zero shadow while in NEXT slot
            Text(
                text = item.text,
                style = crispStyle,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Visible,
                modifier = Modifier.graphicsLayer {
                    alpha = if (glowAnim.value >= 0.999f) 0f else alphaAnim.value
                },
            )
        },
        modifier = Modifier
            .fillMaxSize()
            .testTag(tag),
    ) { measurables, boxConstraints ->
        val unbounded = Constraints(
            minWidth = 0,
            maxWidth = Constraints.Infinity,
            minHeight = 0,
            maxHeight = Constraints.Infinity,
        )
        val glowPlaceable = measurables[0].measure(unbounded)
        val crispPlaceable = measurables[1].measure(unbounded)

        val widthPx = crispPlaceable.width
        val heightPx = crispPlaceable.height
        val baselinePx = crispPlaceable[FirstBaseline].let {
            if (it != AlignmentLine.Unspecified) it.toFloat() else heightPx * 0.78f
        }
        val pivotY = if (heightPx > 0) {
            (baselinePx / heightPx.toFloat()).coerceIn(0f, 1f)
        } else {
            0.5f
        }

        // Anchor unscaled word baseline strictly at layout.currentBaselineY
        val placeX = (layout.lyricCenterX - widthPx * 0.5f).roundToInt()
        val placeY = (layout.currentBaselineY - baselinePx).roundToInt()

        layout(boxConstraints.maxWidth, boxConstraints.maxHeight) {
            val layerBlock: GraphicsLayerScope.() -> Unit = {
                val p = promotionProgress.value
                val currentScale = nextScale + (1f - nextScale) * p
                val slotDeltaY = layout.nextSlotBaselineY - layout.currentBaselineY
                val currentOffsetY = slotDeltaY * (1f - p) + exitDriftPx.value
                scaleX = currentScale
                scaleY = currentScale
                translationY = currentOffsetY
                transformOrigin = TransformOrigin(pivotFractionX = 0.5f, pivotFractionY = pivotY)
            }
            glowPlaceable.placeWithLayer(placeX, placeY, layerBlock = layerBlock)
            crispPlaceable.placeWithLayer(placeX, placeY, layerBlock = layerBlock)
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
