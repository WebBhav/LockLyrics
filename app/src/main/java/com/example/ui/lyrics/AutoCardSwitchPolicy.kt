package com.example.ui.lyrics

import com.example.data.lyrics.LyricsResult
import com.example.domain.lyrics.LyricLine
import kotlin.math.abs

enum class AutoCardReason {
    NONE,
    INTRO_WAIT,
    INSTRUMENTAL_GAP,
    LOADING,
    MISSING_OR_ERROR,
}

data class BreakMemory(
    val songKey: String = "",
    val offsetMs: Int = 0,
    val showingCard: Boolean = false,
    val shownAtClockMs: Long? = null,
    val hiddenAtClockMs: Long? = null,
    val lastPositionMs: Long? = null,
    val lastClockMs: Long? = null,
    val lastReason: AutoCardReason = AutoCardReason.NONE,
    val lastDecisionNote: String = "init",
)

data class BreakStateResult(
    val shouldShowCard: Boolean,
    val reason: AutoCardReason,
    val currentGapMs: Long,
    val thresholdMs: Long,
    val decisionLabel: String,
    val isImmediate: Boolean,
    val memory: BreakMemory,
)

/**
 * Pure, unit-tested break-detection and stability logic determining when the Lyrics view
 * temporarily displays the Music Card during a long intro or instrumental gap.
 */
object AutoCardSwitchPolicy {

    const val DEFAULT_BREAK_MIN_MS = 10_000L
    const val MIN_BREAK_MS = 6_000L
    const val MAX_BREAK_MS = 30_000L
    const val ENTRY_DELAY_MS = 2_000L
    const val PRE_RETURN_LEAD_MS = 800L
    const val MIN_VISIBLE_WINDOW_MS = 2_500L
    const val MIN_DISPLAY_MS = 2_000L
    const val COOLDOWN_MS = 5_000L
    const val LOADING_DELAY_MS = 2_500L
    const val MISSING_WORD_DURATION_MS = 600L
    const val MIN_ESTIMATED_LINE_MS = 1_500L
    const val MS_PER_CHAR = 90L
    const val SEEK_JUMP_THRESHOLD_MS = 1_500L

    /**
     * Computes when a lyric line finishes being sung, capped at [nextStartMs] when provided.
     */
    fun lineEndMs(line: LyricLine, nextStartMs: Long?): Long {
        val start = line.timeMs.coerceAtLeast(0L)
        val rawEnd = when {
            line.words.isNotEmpty() -> {
                val lastWord = line.words.last()
                val wordStart = lastWord.startMs.coerceAtLeast(start)
                if (lastWord.endMs > lastWord.startMs && lastWord.endMs >= start) {
                    lastWord.endMs
                } else {
                    wordStart + MISSING_WORD_DURATION_MS
                }
            }
            line.endTimeMs != null && line.endTimeMs > start -> {
                line.endTimeMs
            }
            else -> {
                val estimated = start + maxOf(MIN_ESTIMATED_LINE_MS, line.text.length.toLong() * MS_PER_CHAR)
                if (nextStartMs != null) minOf(nextStartMs, estimated) else estimated
            }
        }
        val capped = if (nextStartMs != null) minOf(nextStartMs, rawEnd) else rawEnd
        return capped.coerceAtLeast(start)
    }

    /**
     * Pure state transition function that decides whether the Music Card should be shown.
     *
     * Rules:
     * - Measures gaps between LINES only (never between words).
     * - A break qualifies only if `gapMs >= breakMinMs` (same rule for intro `0..firstLine`).
     * - Card appears after 2 s into an instrumental gap (immediately for an intro) and starts
     *   hiding 800 ms before the next line starts. If that leaves < 2.5 s visible, do not show.
     * - Once shown, stays at least 2 s; after hiding, waits 5 s before showing again.
     * - Seeking, track changes, and offset changes recompute immediately with no animation chain.
     * - Pausing never changes the displayed state.
     * - Loading shows nothing for the first 2.5 s, then shows the card.
     */
    fun breakState(
        hasTrack: Boolean,
        isPlaying: Boolean,
        songKey: String,
        offsetMs: Int,
        lyricsResult: LyricsResult,
        lines: List<LyricLine>,
        effectivePositionMs: Long,
        activeLineIndex: Int,
        loadingElapsedMs: Long,
        nowClockMs: Long,
        breakMinMs: Long = DEFAULT_BREAK_MIN_MS,
        memory: BreakMemory = BreakMemory(),
    ): BreakStateResult {
        val thresholdMs = breakMinMs.coerceIn(MIN_BREAK_MS, MAX_BREAK_MS)

        if (!hasTrack) {
            val reset = BreakMemory(
                songKey = songKey,
                offsetMs = offsetMs,
                lastPositionMs = effectivePositionMs,
                lastClockMs = nowClockMs,
                lastDecisionNote = "no_track",
            )
            return BreakStateResult(
                shouldShowCard = false,
                reason = AutoCardReason.NONE,
                currentGapMs = 0L,
                thresholdMs = thresholdMs,
                decisionLabel = "hide (no track)",
                isImmediate = true,
                memory = reset,
            )
        }

        val isResetEvent = songKey != memory.songKey || offsetMs != memory.offsetMs
        val isSeek = if (!isResetEvent && memory.lastPositionMs != null && memory.lastClockMs != null) {
            val posDelta = effectivePositionMs - memory.lastPositionMs
            val clockDelta = (nowClockMs - memory.lastClockMs).coerceAtLeast(0L)
            abs(posDelta - clockDelta) > SEEK_JUMP_THRESHOLD_MS
        } else {
            false
        }

        val gapInfo = measureCurrentGap(
            lines = lines,
            effectivePositionMs = effectivePositionMs,
            activeLineIndex = activeLineIndex,
            thresholdMs = thresholdMs,
        )

        // Pausing never changes the card state.
        if (!isPlaying && !isResetEvent) {
            val pausedMemory = memory.copy(
                lastPositionMs = effectivePositionMs,
                lastClockMs = nowClockMs,
            )
            val label = if (memory.showingCard) "show (paused hold)" else "hide (paused hold)"
            return BreakStateResult(
                shouldShowCard = memory.showingCard,
                reason = memory.lastReason,
                currentGapMs = gapInfo.gapMs,
                thresholdMs = thresholdMs,
                decisionLabel = label,
                isImmediate = false,
                memory = pausedMemory,
            )
        }

        // Determine the raw desired state ignoring min-display/cooldown timers.
        val (rawShow, rawReason, rawNote) = when (lyricsResult) {
            is LyricsResult.NotFound,
            is LyricsResult.Error,
            -> Triple(true, AutoCardReason.MISSING_OR_ERROR, "missing/error")

            is LyricsResult.Loading -> {
                if (loadingElapsedMs >= LOADING_DELAY_MS) {
                    Triple(true, AutoCardReason.LOADING, "loading>=2.5s")
                } else {
                    Triple(false, AutoCardReason.NONE, "loading<2.5s")
                }
            }

            is LyricsResult.Plain -> Triple(false, AutoCardReason.NONE, "plain")
            is LyricsResult.Idle -> Triple(false, AutoCardReason.NONE, "idle")

            is LyricsResult.Synced -> {
                if (lines.isEmpty()) {
                    Triple(true, AutoCardReason.MISSING_OR_ERROR, "empty_synced")
                } else if (gapInfo.shouldShowInGap) {
                    val r = if (gapInfo.isIntro) AutoCardReason.INTRO_WAIT else AutoCardReason.INSTRUMENTAL_GAP
                    val n = if (gapInfo.isIntro) "intro_break" else "gap_break"
                    Triple(true, r, n)
                } else {
                    Triple(false, AutoCardReason.NONE, gapInfo.note)
                }
            }
        }

        // Immediate recompute on seek, track change, or offset change (no timers, no animation chain).
        if (isResetEvent || isSeek) {
            val nextMemory = BreakMemory(
                songKey = songKey,
                offsetMs = offsetMs,
                showingCard = rawShow,
                shownAtClockMs = if (rawShow) nowClockMs else null,
                hiddenAtClockMs = null,
                lastPositionMs = effectivePositionMs,
                lastClockMs = nowClockMs,
                lastReason = rawReason,
                lastDecisionNote = rawNote,
            )
            val trigger = if (isResetEvent) "recompute" else "seek"
            val verb = if (rawShow) "show" else "hide"
            return BreakStateResult(
                shouldShowCard = rawShow,
                reason = rawReason,
                currentGapMs = gapInfo.gapMs,
                thresholdMs = thresholdMs,
                decisionLabel = "$verb ($rawNote, $trigger)",
                isImmediate = true,
                memory = nextMemory,
            )
        }

        // Normal continuous playback: apply min-display (2 s) and post-hide cooldown (5 s).
        val currentlyShowing = memory.showingCard
        var finalShow = rawShow
        var finalReason = rawReason
        var finalNote = rawNote
        var shownAt = memory.shownAtClockMs
        var hiddenAt = memory.hiddenAtClockMs

        if (currentlyShowing && !rawShow) {
            val elapsedShown = if (shownAt != null) (nowClockMs - shownAt).coerceAtLeast(0L) else MIN_DISPLAY_MS
            if (elapsedShown < MIN_DISPLAY_MS) {
                finalShow = true
                finalReason = memory.lastReason
                finalNote = "min_display_hold"
            } else {
                shownAt = null
                hiddenAt = nowClockMs
            }
        } else if (!currentlyShowing && rawShow) {
            val isBreakReason = rawReason == AutoCardReason.INTRO_WAIT || rawReason == AutoCardReason.INSTRUMENTAL_GAP
            val elapsedHidden = if (hiddenAt != null) (nowClockMs - hiddenAt).coerceAtLeast(0L) else COOLDOWN_MS
            if (isBreakReason && elapsedHidden < COOLDOWN_MS) {
                finalShow = false
                finalReason = AutoCardReason.NONE
                finalNote = "cooldown"
            } else {
                shownAt = nowClockMs
                hiddenAt = null
            }
        } else if (currentlyShowing && shownAt == null) {
            shownAt = nowClockMs
        }

        val nextMemory = BreakMemory(
            songKey = songKey,
            offsetMs = offsetMs,
            showingCard = finalShow,
            shownAtClockMs = shownAt,
            hiddenAtClockMs = hiddenAt,
            lastPositionMs = effectivePositionMs,
            lastClockMs = nowClockMs,
            lastReason = finalReason,
            lastDecisionNote = finalNote,
        )
        val verb = if (finalShow) "show" else "hide"
        return BreakStateResult(
            shouldShowCard = finalShow,
            reason = finalReason,
            currentGapMs = gapInfo.gapMs,
            thresholdMs = thresholdMs,
            decisionLabel = "$verb ($finalNote)",
            isImmediate = false,
            memory = nextMemory,
        )
    }

    private data class GapInfo(
        val gapMs: Long,
        val isIntro: Boolean,
        val shouldShowInGap: Boolean,
        val note: String,
    )

    private fun measureCurrentGap(
        lines: List<LyricLine>,
        effectivePositionMs: Long,
        activeLineIndex: Int,
        thresholdMs: Long,
    ): GapInfo {
        if (lines.isEmpty()) {
            return GapInfo(gapMs = 0L, isIntro = false, shouldShowInGap = false, note = "no_lines")
        }

        val firstLine = lines.first()
        if (effectivePositionMs < firstLine.timeMs) {
            val gapMs = firstLine.timeMs.coerceAtLeast(0L)
            if (gapMs < thresholdMs) {
                return GapInfo(gapMs, isIntro = true, shouldShowInGap = false, note = "intro<threshold")
            }
            val windowStart = 0L
            val windowEnd = firstLine.timeMs - PRE_RETURN_LEAD_MS
            val visibleWindow = windowEnd - windowStart
            if (visibleWindow < MIN_VISIBLE_WINDOW_MS) {
                return GapInfo(gapMs, isIntro = true, shouldShowInGap = false, note = "window<2.5s")
            }
            val inWindow = effectivePositionMs >= windowStart && effectivePositionMs < windowEnd
            return GapInfo(
                gapMs = gapMs,
                isIntro = true,
                shouldShowInGap = inWindow,
                note = if (inWindow) "intro_break" else "intro_pre_return",
            )
        }

        val resolvedIndex = if (activeLineIndex in lines.indices) {
            activeLineIndex
        } else {
            lines.indexOfLast { it.timeMs <= effectivePositionMs }
        }
        val currentLine = lines.getOrNull(resolvedIndex)
        val nextLine = lines.getOrNull(resolvedIndex + 1)
        if (currentLine == null || nextLine == null) {
            return GapInfo(gapMs = 0L, isIntro = false, shouldShowInGap = false, note = "end_of_song")
        }

        val gapStartMs = lineEndMs(currentLine, nextLine.timeMs)
        val gapEndMs = nextLine.timeMs
        val gapMs = (gapEndMs - gapStartMs).coerceAtLeast(0L)

        if (gapMs < thresholdMs) {
            return GapInfo(gapMs, isIntro = false, shouldShowInGap = false, note = "gap<threshold")
        }

        val windowStart = gapStartMs + ENTRY_DELAY_MS
        val windowEnd = gapEndMs - PRE_RETURN_LEAD_MS
        val visibleWindow = windowEnd - windowStart
        if (visibleWindow < MIN_VISIBLE_WINDOW_MS) {
            return GapInfo(gapMs, isIntro = false, shouldShowInGap = false, note = "window<2.5s")
        }

        return when {
            effectivePositionMs < windowStart -> GapInfo(gapMs, false, false, "entry_delay")
            effectivePositionMs >= windowEnd -> GapInfo(gapMs, false, false, "pre_return")
            else -> GapInfo(gapMs, false, true, "gap_break")
        }
    }
}
