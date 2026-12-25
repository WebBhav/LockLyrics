package com.example.ui.lyrics

import com.example.data.settings.LyricsPage
import com.example.domain.lyrics.LyricLine
import com.example.domain.lyrics.LyricWord
import com.example.domain.sync.WordTimingDistributor
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

const val CONSTELLATION_MAX_WORDS_PER_CLUSTER = 9
const val CONSTELLATION_MAX_STARS_ON_SCREEN = 40
const val CONSTELLATION_SKY_DOT_COUNT = 60
const val CONSTELLATION_ZONE_MARGIN_DP = 16f
const val CONSTELLATION_TILT_MAX_DP = 10f
const val CONSTELLATION_CLUSTER_FADE_OUT_MS = 400L
const val CONSTELLATION_LINE_GROW_MS = 220L
const val CONSTELLATION_RING_PULSE_MS = 650L
const val CONSTELLATION_SPARK_BURST_MS = 520L
const val CONSTELLATION_FLASH_HALO_MS = 320L
const val CONSTELLATION_SPARK_COUNT = 8
const val CONSTELLATION_PREVIOUS_ZONE_ALPHA = 0.40f
const val CONSTELLATION_EXTRA_EDGE_CHANCE = 0.40f
const val CONSTELLATION_MIN_DIST_FACTOR = 0.12f
const val CONSTELLATION_SEEK_THRESHOLD_MS = 1_500L
const val CONSTELLATION_PAST_STAR_DP = 7.5f
const val CONSTELLATION_CURRENT_STAR_DP = 26f
const val CONSTELLATION_RING_RADIUS_DP = 21f
const val CONSTELLATION_RING_PULSE_MAX_RADIUS_DP = 38f
const val CONSTELLATION_RING_STROKE_DP = 1.8f
const val CONSTELLATION_EDGE_STROKE_DP = 1.0f

data class ConstellationRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    val width: Float get() = (right - left).coerceAtLeast(0f)
    val height: Float get() = (bottom - top).coerceAtLeast(0f)

    fun inset(margin: Float): ConstellationRect {
        val safeM = margin.coerceAtLeast(0f)
        val maxM = min(width, height) * 0.45f
        val m = min(safeM, maxM)
        return ConstellationRect(left + m, top + m, right - m, bottom - m)
    }

    fun intersects(other: ConstellationRect, padding: Float = 0f): Boolean {
        return !(right + padding <= other.left ||
            other.right + padding <= left ||
            bottom + padding <= other.top ||
            other.bottom + padding <= top)
    }

    fun overlapArea(other: ConstellationRect): Float {
        val ox = (min(right, other.right) - max(left, other.left)).coerceAtLeast(0f)
        val oy = (min(bottom, other.bottom) - max(top, other.top)).coerceAtLeast(0f)
        return ox * oy
    }

    fun containsInside(outer: ConstellationRect): Boolean {
        return left >= outer.left && top >= outer.top && right <= outer.right && bottom <= outer.bottom
    }
}

data class ConstellationWord(
    val text: String,
    val startMs: Long,
    val endMs: Long,
)

data class ConstellationCluster(
    val clusterIndex: Int,
    val lineIndex: Int,
    val subIndex: Int,
    val words: List<ConstellationWord>,
    val startMs: Long,
    val endMs: Long,
)

data class StarPoint(
    val index: Int,
    val x: Float,
    val y: Float,
    val text: String,
    val startMs: Long,
    val endMs: Long,
)

data class ConstellationEdge(
    val fromIndex: Int,
    val toIndex: Int,
    val startMs: Long,
    val isExtra: Boolean,
)

data class SkyDot(
    val nx: Float,
    val ny: Float,
    val radiusDp: Float,
    val periodSec: Float,
    val phaseRad: Float,
)

data class LabelSize(
    val widthPx: Float,
    val heightPx: Float,
)

data class PlacedLabel(
    val starIndex: Int,
    val rect: ConstellationRect,
    val side: LabelSide,
)

enum class LabelSide {
    BELOW,
    ABOVE,
    RIGHT,
    LEFT,
}

data class ConstellationZones(
    val zone0: ConstellationRect,
    val zone1: ConstellationRect,
)

data class ZoneSlot(
    val zoneIndex: Int,
    val clusterIndex: Int,
    val isActive: Boolean,
    val rebuiltInstant: Boolean,
)

data class FadingClusterSlot(
    val zoneIndex: Int,
    val clusterIndex: Int,
    val fadeStartClockMs: Long,
)

data class ConstellationState(
    val songKey: String = "",
    val offsetMs: Int = 0,
    val activeClusterIndex: Int = -1,
    val activeWordIndex: Int = -1,
    val activeZoneIndex: Int = 0,
    val zone0: ZoneSlot? = null,
    val zone1: ZoneSlot? = null,
    val fadingCluster: FadingClusterSlot? = null,
    val wordStartedClockMs: Long = 0L,
    val lastPositionMs: Long = 0L,
    val lastUpdateClockMs: Long = 0L,
    val isInstantRebuild: Boolean = true,
)

/**
 * Pure page-availability helper:
 * - WORD (real word timings) + setting Auto -> 3 pages: Lyrics, Constellation, Music card.
 * - Otherwise -> 2 pages: Lyrics, Music card.
 */
fun availableLyricsPages(
    hasRealWordTiming: Boolean,
    constellationEnabled: Boolean,
): List<LyricsPage> {
    return if (hasRealWordTiming && constellationEnabled) {
        listOf(LyricsPage.LYRICS, LyricsPage.CONSTELLATION, LyricsPage.MUSIC_CARD)
    } else {
        listOf(LyricsPage.LYRICS, LyricsPage.MUSIC_CARD)
    }
}

/**
 * Maps a preferred [LyricsPage] kind to its index within [pages], falling back to Lyrics when
 * the preferred kind is unavailable for the current song.
 */
fun resolvePagerIndex(
    targetPage: LyricsPage,
    pages: List<LyricsPage>,
): Int {
    if (pages.isEmpty()) return 0
    val exact = pages.indexOf(targetPage)
    if (exact >= 0) return exact
    return pages.indexOf(LyricsPage.LYRICS).coerceAtLeast(0)
}

/**
 * Deterministic 64-bit SplitMix PRNG (no allocations, pure Kotlin, identical across JVM/Android).
 */
class DeterministicRandom(seed: Long) {
    private var state: Long = seed

    fun nextLong(): Long {
        state += -7046029254386353131L // 0x9E3779B97F4A7C15
        var z = state
        z = (z xor (z ushr 30)) * -4658895280553007687L // 0xBF58476D1CE4E5B9
        z = (z xor (z ushr 27)) * -7723592293110705685L // 0x94D049BB133111EB
        return z xor (z ushr 31)
    }

    fun nextFloat(): Float {
        return ((nextLong() ushr 40).toInt()) / 16_777_216f // [0, 1)
    }

    fun range(minValue: Float, maxValue: Float): Float {
        return minValue + (maxValue - minValue) * nextFloat()
    }

    fun nextInt(bound: Int): Int {
        if (bound <= 1) return 0
        val raw = nextLong() and Long.MAX_VALUE
        return (raw % bound.toLong()).toInt()
    }
}

/**
 * Stable 64-bit FNV-1a-style seed derived from [songKey], [lineIndex], and [subIndex].
 */
fun constellationSeed(songKey: String, lineIndex: Int, subIndex: Int = 0): Long {
    var h = -3750763034362895579L // 0xCBF29CE484222325
    val prime = 1099511628211L
    for (ch in songKey) {
        h = (h xor ch.code.toLong()) * prime
    }
    h = (h xor lineIndex.toLong()) * prime
    h = (h xor (subIndex.toLong() shl 17)) * prime
    return h
}

/**
 * Generates [count] deterministic background sky dots fixed per [songKey].
 */
fun generateSkyDots(
    songKey: String,
    count: Int = CONSTELLATION_SKY_DOT_COUNT,
): List<SkyDot> {
    val rng = DeterministicRandom(constellationSeed(songKey, lineIndex = -999, subIndex = 17))
    return List(count.coerceAtLeast(0)) {
        SkyDot(
            nx = rng.range(0.02f, 0.98f),
            ny = rng.range(0.02f, 0.98f),
            radiusDp = rng.range(0.8f, 1.8f),
            periodSec = rng.range(2.0f, 6.0f),
            phaseRad = rng.range(0f, (2.0 * PI).toFloat()),
        )
    }
}

/**
 * Computes twinkle alpha strictly in `[0.15f, 0.60f]`.
 */
fun skyDotAlpha(dot: SkyDot, timeSec: Float, twinkleEnabled: Boolean): Float {
    if (!twinkleEnabled || dot.periodSec <= 0.01f) return 0.35f
    val angle = (2.0 * PI * timeSec / dot.periodSec) + dot.phaseRad
    val wave = 0.5f + 0.5f * sin(angle).toFloat()
    return (0.15f + 0.45f * wave).coerceIn(0.15f, 0.60f)
}

/**
 * Converts sanitized word-timed [lines] into ordered constellation clusters.
 * Lines longer than [maxWordsPerCluster] (9) are split at the longest word gap recursively
 * so every cluster contains between 1 and [maxWordsPerCluster] words.
 */
fun buildConstellationClusters(
    lines: List<LyricLine>,
    maxWordsPerCluster: Int = CONSTELLATION_MAX_WORDS_PER_CLUSTER,
): List<ConstellationCluster> {
    if (lines.isEmpty()) return emptyList()
    val safeMax = maxWordsPerCluster.coerceAtLeast(2)
    val clusters = ArrayList<ConstellationCluster>(lines.size)
    var clusterIndex = 0

    for (lineIdx in lines.indices) {
        val line = lines[lineIdx]
        if (WordTimingDistributor.isInstrumentalLine(line.text)) continue
        if (line.words.isEmpty()) continue

        val nextLineStart = lines.getOrNull(lineIdx + 1)?.timeMs
        val cleanWords = ArrayList<ConstellationWord>(line.words.size)
        line.words.forEachIndexed { wIdx, w ->
            if (w.text.isNotBlank()) {
                val safeStart = w.startMs.coerceAtLeast(0L)
                val nextWordStart = line.words.getOrNull(wIdx + 1)?.startMs
                val safeEnd = resolveSafeWordEnd(w, safeStart, nextWordStart, nextLineStart)
                cleanWords.add(ConstellationWord(w.text, safeStart, safeEnd))
            }
        }
        if (cleanWords.isEmpty()) continue

        val groups = splitWordsAtLongestGap(cleanWords, safeMax)
        groups.forEachIndexed { subIdx, group ->
            clusters.add(
                ConstellationCluster(
                    clusterIndex = clusterIndex++,
                    lineIndex = lineIdx,
                    subIndex = subIdx,
                    words = group,
                    startMs = group.first().startMs,
                    endMs = group.last().endMs,
                )
            )
        }
    }
    return clusters
}

private fun resolveSafeWordEnd(
    word: LyricWord,
    safeStart: Long,
    nextWordStart: Long?,
    nextLineStart: Long?,
): Long {
    if (word.endMs > safeStart) return word.endMs
    val fallback = safeStart + AutoCardSwitchPolicy.MISSING_WORD_DURATION_MS
    return when {
        nextWordStart != null && nextWordStart > safeStart -> minOf(fallback, nextWordStart)
        nextLineStart != null && nextLineStart > safeStart -> minOf(fallback, nextLineStart)
        else -> fallback
    }
}

/**
 * Splits [words] into sub-lists of at most [maxWords] words by recursively splitting at the
 * longest gap between consecutive words (breaking ties toward the center for balanced clusters).
 */
fun splitWordsAtLongestGap(
    words: List<ConstellationWord>,
    maxWords: Int = CONSTELLATION_MAX_WORDS_PER_CLUSTER,
): List<List<ConstellationWord>> {
    val safeMax = maxWords.coerceAtLeast(2)
    if (words.size <= safeMax) return if (words.isEmpty()) emptyList() else listOf(words)

    val mid = words.size / 2
    var bestSplit = mid
    var bestGap = Long.MIN_VALUE
    var bestDistFromMid = Int.MAX_VALUE

    for (i in 1 until words.size) {
        val gap = (words[i].startMs - words[i - 1].endMs).coerceAtLeast(0L)
        val distFromMid = kotlin.math.abs(i - mid)
        if (gap > bestGap || (gap == bestGap && distFromMid < bestDistFromMid)) {
            bestGap = gap
            bestSplit = i
            bestDistFromMid = distFromMid
        }
    }

    val left = splitWordsAtLongestGap(words.subList(0, bestSplit), safeMax)
    val right = splitWordsAtLongestGap(words.subList(bestSplit, words.size), safeMax)
    return left + right
}

/**
 * Splits [area] into two zones:
 * - Portrait: top and bottom halves.
 * - Landscape: left and right halves of the lyric area.
 */
fun computeConstellationZones(
    area: ConstellationRect,
    isLandscape: Boolean,
    zoneGapPx: Float = 0f,
): ConstellationZones {
    val halfGap = (zoneGapPx.coerceAtLeast(0f)) * 0.5f
    return if (isLandscape) {
        val midX = (area.left + area.right) * 0.5f
        ConstellationZones(
            zone0 = ConstellationRect(area.left, area.top, (midX - halfGap).coerceAtLeast(area.left), area.bottom),
            zone1 = ConstellationRect((midX + halfGap).coerceAtMost(area.right), area.top, area.right, area.bottom),
        )
    } else {
        val midY = (area.top + area.bottom) * 0.5f
        ConstellationZones(
            zone0 = ConstellationRect(area.left, area.top, area.right, (midY - halfGap).coerceAtLeast(area.top)),
            zone1 = ConstellationRect(area.left, (midY + halfGap).coerceAtMost(area.bottom), area.right, area.bottom),
        )
    }
}

/**
 * Picks a deterministic random sub-region inside [area] so each constellation appears at a
 * different location and scale across the sky (upper-left, center, lower-right, wide, compact, etc.).
 */
fun pickRandomConstellationRegion(
    area: ConstellationRect,
    songKey: String,
    lineIndex: Int,
    subIndex: Int = 0,
): ConstellationRect {
    val rng = DeterministicRandom(constellationSeed(songKey, lineIndex, subIndex) xor 0x3F1B7A2DL)
    val fullW = area.width.coerceAtLeast(1f)
    val fullH = area.height.coerceAtLeast(1f)
    val isWide = fullW > fullH

    val regionW = fullW * if (isWide) rng.range(0.58f, 0.86f) else rng.range(0.68f, 0.94f)
    val regionH = fullH * if (isWide) rng.range(0.62f, 0.92f) else rng.range(0.44f, 0.72f)

    val maxOffsetX = (fullW - regionW).coerceAtLeast(0f)
    val maxOffsetY = (fullH - regionH).coerceAtLeast(0f)
    val left = area.left + maxOffsetX * rng.nextFloat()
    val top = area.top + maxOffsetY * rng.nextFloat()

    return ConstellationRect(
        left = left,
        top = top,
        right = (left + regionW).coerceAtMost(area.right),
        bottom = (top + regionH).coerceAtMost(area.bottom),
    )
}

/**
 * Deterministic organic random constellation layout inside [zone] inset by [marginPx]:
 * - Starts at a random anchor point and direction so shapes vary freely across lines
 *   (arcs, diagonals, branches, drifting clusters — never fixed horizontal rows).
 * - Enforces minimum separation `0.12 * min(zone.width, zone.height)` between stars while
 *   keeping every star strictly inside the inset zone.
 */
fun layoutClusterStars(
    cluster: ConstellationCluster,
    zone: ConstellationRect,
    songKey: String,
    marginPx: Float,
): List<StarPoint> {
    if (cluster.words.isEmpty()) return emptyList()
    val inner = zone.inset(marginPx)
    val innerW = inner.width.coerceAtLeast(1f)
    val innerH = inner.height.coerceAtLeast(1f)
    val minSpacing = CONSTELLATION_MIN_DIST_FACTOR * min(zone.width, zone.height)
    val rng = DeterministicRandom(constellationSeed(songKey, cluster.lineIndex, cluster.subIndex))

    val xs = FloatArray(cluster.words.size)
    val ys = FloatArray(cluster.words.size)

    val centerX = (inner.left + inner.right) * 0.5f
    val centerY = (inner.top + inner.bottom) * 0.5f
    val baseStep = max(minSpacing * 1.18f, min(innerW, innerH) * rng.range(0.18f, 0.28f))

    // Random starting spot (biased toward an edge or quadrant so the constellation sweeps naturally)
    var angle = rng.range(0f, (2.0 * PI).toFloat())
    var x = inner.left + innerW * rng.range(0.12f, 0.88f)
    var y = inner.top + innerH * rng.range(0.12f, 0.88f)
    // Prefer heading roughly toward the opposite side of the center so the walk unfolds nicely
    if (cluster.words.size >= 3) {
        val toCenterAngle = kotlin.math.atan2((centerY - y).toDouble(), (centerX - x).toDouble()).toFloat()
        angle = toCenterAngle + rng.range(-0.95f, 0.95f)
    }

    for (i in cluster.words.indices) {
        if (i > 0) {
            val turn = rng.range(-1.15f, 1.15f) // organic bend (+/- ~66 deg)
            angle += turn
            val step = baseStep * rng.range(0.85f, 1.32f)
            var nextX = x + cos(angle) * step
            var nextY = y + sin(angle) * step

            // Bounce softly inward if stepping outside the inset rect
            if (nextX < inner.left || nextX > inner.right) {
                angle = (PI - angle).toFloat() + rng.range(-0.35f, 0.35f)
                nextX = (x + cos(angle) * step).coerceIn(inner.left, inner.right)
            }
            if (nextY < inner.top || nextY > inner.bottom) {
                angle = -angle + rng.range(-0.35f, 0.35f)
                nextY = (y + sin(angle) * step).coerceIn(inner.top, inner.bottom)
            }
            x = nextX.coerceIn(inner.left, inner.right)
            y = nextY.coerceIn(inner.top, inner.bottom)
        }

        // Check minimum spacing against already placed stars; try organic random spots if too close
        var attempts = 0
        while (attempts < 32 && hasTooCloseStar(xs, ys, i, x, y, minSpacing)) {
            if (attempts < 12) {
                val testAngle = rng.range(0f, (2.0 * PI).toFloat())
                val testDist = minSpacing * rng.range(1.1f, 1.9f)
                x = (xs[max(0, i - 1)] + cos(testAngle) * testDist).coerceIn(inner.left, inner.right)
                y = (ys[max(0, i - 1)] + sin(testAngle) * testDist).coerceIn(inner.top, inner.bottom)
            } else {
                x = rng.range(inner.left, inner.right)
                y = rng.range(inner.top, inner.bottom)
            }
            attempts++
        }

        xs[i] = x
        ys[i] = y
    }

    // Deterministic gentle repulsion pass to fix any remaining close pairs while staying inside bounds
    val maxPasses = 40
    for (pass in 0 until maxPasses) {
        var moved = false
        for (i in cluster.words.indices) {
            for (j in i + 1 until cluster.words.size) {
                val dx = xs[j] - xs[i]
                val dy = ys[j] - ys[i]
                val dist = hypot(dx, dy)
                if (dist < minSpacing) {
                    val safeDist = if (dist < 0.001f) 0.001f else dist
                    val push = (minSpacing - dist) * 0.52f
                    val nx = if (dist < 0.001f) cos((i * 1.7 + j * 0.9)).toFloat() else dx / safeDist
                    val ny = if (dist < 0.001f) sin((i * 1.7 + j * 0.9)).toFloat() else dy / safeDist
                    xs[i] = (xs[i] - nx * push).coerceIn(inner.left, inner.right)
                    ys[i] = (ys[i] - ny * push).coerceIn(inner.top, inner.bottom)
                    xs[j] = (xs[j] + nx * push).coerceIn(inner.left, inner.right)
                    ys[j] = (ys[j] + ny * push).coerceIn(inner.top, inner.bottom)
                    moved = true
                }
            }
        }
        if (!moved) break
    }

    return cluster.words.mapIndexed { idx, word ->
        StarPoint(
            index = idx,
            x = xs[idx],
            y = ys[idx],
            text = word.text,
            startMs = word.startMs,
            endMs = word.endMs,
        )
    }
}

private fun hasTooCloseStar(
    xs: FloatArray,
    ys: FloatArray,
    count: Int,
    x: Float,
    y: Float,
    minSpacing: Float,
): Boolean {
    val minSq = minSpacing * minSpacing
    for (i in 0 until count) {
        val dx = xs[i] - x
        val dy = ys[i] - y
        if (dx * dx + dy * dy < minSq) return true
    }
    return false
}

/**
 * Generates constellation links inside a single cluster:
 * - Each star `i >= 1` connects to its previous star `i - 1` (growing over 220 ms ease-out).
 * - With a deterministic 40% chance, each star `i >= 2` also connects to one earlier star
 *   (`j < i - 1`), choosing the nearest earlier star so the constellation reads cleanly.
 * - Maximum of 2 links originating from any star (`outgoingCount[i] <= 2`).
 */
fun generateClusterEdges(
    stars: List<StarPoint>,
    songKey: String,
    lineIndex: Int,
    subIndex: Int = 0,
): List<ConstellationEdge> {
    if (stars.size < 2) return emptyList()
    val rng = DeterministicRandom(constellationSeed(songKey, lineIndex, subIndex) xor 0x5A3C91FBL)
    val edges = ArrayList<ConstellationEdge>(stars.size * 2)

    for (i in 1 until stars.size) {
        val curr = stars[i]
        // Primary sequential link from previous star
        edges.add(
            ConstellationEdge(
                fromIndex = i - 1,
                toIndex = i,
                startMs = curr.startMs,
                isExtra = false,
            )
        )

        // 40% chance to add ONE extra link to an earlier star in the same cluster (max 2 links per star)
        if (i >= 2 && rng.nextFloat() < CONSTELLATION_EXTRA_EDGE_CHANCE) {
            var nearestIdx = 0
            var nearestDistSq = Float.MAX_VALUE
            for (j in 0 until i - 1) {
                val dx = stars[j].x - curr.x
                val dy = stars[j].y - curr.y
                val dSq = dx * dx + dy * dy
                if (dSq < nearestDistSq) {
                    nearestDistSq = dSq
                    nearestIdx = j
                }
            }
            edges.add(
                ConstellationEdge(
                    fromIndex = nearestIdx,
                    toIndex = i,
                    startMs = curr.startMs,
                    isExtra = true,
                )
            )
        }
    }
    return edges
}

/**
 * Places each word label by trying BELOW, ABOVE, RIGHT, LEFT around its star and selecting the
 * first candidate that stays inside [zone] and does not overlap any previously placed label.
 * Falls back to the clamped candidate with the smallest overlap area.
 */
fun placeClusterLabels(
    stars: List<StarPoint>,
    labelSizes: List<LabelSize>,
    zone: ConstellationRect,
    starOffsetsPx: List<Float>,
    paddingPx: Float = 4f,
): List<PlacedLabel> {
    if (stars.isEmpty()) return emptyList()
    val placed = ArrayList<PlacedLabel>(stars.size)
    val placedRects = ArrayList<ConstellationRect>(stars.size)

    for (i in stars.indices) {
        val star = stars[i]
        val size = labelSizes.getOrNull(i) ?: continue
        val offset = starOffsetsPx.getOrElse(i) { 12f }
        val w = size.widthPx
        val h = size.heightPx

        val candidates = arrayOf(
            LabelSide.BELOW to ConstellationRect(star.x - w * 0.5f, star.y + offset, star.x + w * 0.5f, star.y + offset + h),
            LabelSide.ABOVE to ConstellationRect(star.x - w * 0.5f, star.y - offset - h, star.x + w * 0.5f, star.y - offset),
            LabelSide.RIGHT to ConstellationRect(star.x + offset, star.y - h * 0.5f, star.x + offset + w, star.y + h * 0.5f),
            LabelSide.LEFT to ConstellationRect(star.x - offset - w, star.y - h * 0.5f, star.x - offset, star.y + h * 0.5f),
        )

        var chosen: Pair<LabelSide, ConstellationRect>? = null
        for (candidate in candidates) {
            val rect = candidate.second
            if (rect.containsInside(zone) && placedRects.none { it.intersects(rect, paddingPx) }) {
                chosen = candidate
                break
            }
        }

        val finalChoice = if (chosen != null) {
            chosen
        } else {
            var bestSide = LabelSide.BELOW
            var bestRect = clampRectInside(candidates[0].second, zone)
            var bestPenalty = Float.MAX_VALUE
            for ((side, rawRect) in candidates) {
                val clamped = clampRectInside(rawRect, zone)
                var overlap = 0f
                for (existing in placedRects) {
                    overlap += clamped.overlapArea(existing)
                }
                if (overlap < bestPenalty) {
                    bestPenalty = overlap
                    bestSide = side
                    bestRect = clamped
                }
            }
            bestSide to bestRect
        }

        placed.add(PlacedLabel(starIndex = i, rect = finalChoice.second, side = finalChoice.first))
        placedRects.add(finalChoice.second)
    }

    return placed
}

private fun clampRectInside(rect: ConstellationRect, outer: ConstellationRect): ConstellationRect {
    val w = rect.width.coerceAtMost(outer.width)
    val h = rect.height.coerceAtMost(outer.height)
    val left = rect.left.coerceIn(outer.left, (outer.right - w).coerceAtLeast(outer.left))
    val top = rect.top.coerceIn(outer.top, (outer.bottom - h).coerceAtLeast(outer.top))
    return ConstellationRect(left, top, left + w, top + h)
}

/**
 * Resolves the `(clusterIndex, wordIndexInCluster)` active or most recently started at [positionMs].
 * Before the first cluster starts, returns `(0, -1)` if [clusters] is non-empty.
 */
fun resolveConstellationCursor(
    clusters: List<ConstellationCluster>,
    positionMs: Long,
): Pair<Int, Int> {
    if (clusters.isEmpty()) return -1 to -1
    val clusterIdx = clusters.indexOfLast { it.startMs <= positionMs }
    if (clusterIdx < 0) return 0 to -1
    val cluster = clusters[clusterIdx]
    val wordIdx = cluster.words.indexOfLast { it.startMs <= positionMs }.coerceAtLeast(0)
    return clusterIdx to wordIdx
}

/**
 * Rebuilds the Constellation state immediately for seeks, skips, song changes, offset changes,
 * or switching onto the Constellation page — showing current and previous cluster fully lit up
 * to the current word with zero animation chain.
 */
fun rebuildConstellationState(
    songKey: String,
    offsetMs: Int,
    clusters: List<ConstellationCluster>,
    positionMs: Long,
    nowClockMs: Long,
): ConstellationState {
    if (clusters.isEmpty()) {
        return ConstellationState(
            songKey = songKey,
            offsetMs = offsetMs,
            lastPositionMs = positionMs,
            lastUpdateClockMs = nowClockMs,
            isInstantRebuild = true,
        )
    }
    val (clusterIdx, wordIdx) = resolveConstellationCursor(clusters, positionMs)
    return ConstellationState(
        songKey = songKey,
        offsetMs = offsetMs,
        activeClusterIndex = clusterIdx,
        activeWordIndex = wordIdx,
        activeZoneIndex = 0,
        zone0 = ZoneSlot(zoneIndex = 0, clusterIndex = clusterIdx, isActive = true, rebuiltInstant = true),
        zone1 = null,
        fadingCluster = null,
        wordStartedClockMs = nowClockMs - 10_000L, // fully settled, no pulse/spring chain
        lastPositionMs = positionMs,
        lastUpdateClockMs = nowClockMs,
        isInstantRebuild = true,
    )
}

/**
 * Pure state machine advancing Constellation clusters across the two reusable zones:
 * - On song/offset change, forceRebuild, or seek jump (> 1.5 s deviation), rebuilds immediately.
 * - When paused, freezes the displayed state completely.
 * - When moving forward to the next cluster, dims the old active zone to 40% and reuses the
 *   opposite zone (fading out its older cluster over 400 ms).
 */
fun advanceConstellationState(
    previous: ConstellationState,
    songKey: String,
    offsetMs: Int,
    clusters: List<ConstellationCluster>,
    positionMs: Long,
    isPlaying: Boolean,
    nowClockMs: Long,
    forceRebuild: Boolean = false,
): ConstellationState {
    val resetEvent = forceRebuild ||
        previous.songKey != songKey ||
        previous.offsetMs != offsetMs ||
        (previous.activeClusterIndex < 0 && clusters.isNotEmpty())

    if (resetEvent) {
        return rebuildConstellationState(songKey, offsetMs, clusters, positionMs, nowClockMs)
    }
    if (clusters.isEmpty()) {
        return previous.copy(
            activeClusterIndex = -1,
            activeWordIndex = -1,
            zone0 = null,
            zone1 = null,
            fadingCluster = null,
            lastPositionMs = positionMs,
            lastUpdateClockMs = nowClockMs,
        )
    }

    val posDelta = positionMs - previous.lastPositionMs
    val clockDelta = if (isPlaying) (nowClockMs - previous.lastUpdateClockMs).coerceAtLeast(0L) else 0L
    val isSeek = kotlin.math.abs(posDelta - clockDelta) > CONSTELLATION_SEEK_THRESHOLD_MS
    if (isSeek) {
        return rebuildConstellationState(songKey, offsetMs, clusters, positionMs, nowClockMs)
    }

    // Pause freezes the page completely
    if (!isPlaying) {
        return previous.copy(lastUpdateClockMs = nowClockMs)
    }

    val (nextClusterIdx, nextWordIdx) = resolveConstellationCursor(clusters, positionMs)

    // Clear expired fading cluster once 400 ms have elapsed
    val activeFading = previous.fadingCluster?.takeIf {
        (nowClockMs - it.fadeStartClockMs) < CONSTELLATION_CLUSTER_FADE_OUT_MS
    }

    if (nextClusterIdx != previous.activeClusterIndex) {
        // Non-adjacent jump (e.g., line skip) -> instant rebuild without animation chain
        if (nextClusterIdx != previous.activeClusterIndex + 1) {
            return rebuildConstellationState(songKey, offsetMs, clusters, positionMs, nowClockMs)
        }

        // Single active constellation at a time: fade out the outgoing cluster smoothly over 400 ms
        // while the new constellation forms at a fresh random location and shape.
        val outgoingSlot = previous.zone0
        val nextFading = outgoingSlot?.let {
            FadingClusterSlot(
                zoneIndex = 0,
                clusterIndex = it.clusterIndex,
                fadeStartClockMs = nowClockMs,
            )
        } ?: activeFading

        val newActiveSlot = ZoneSlot(
            zoneIndex = 0,
            clusterIndex = nextClusterIdx,
            isActive = true,
            rebuiltInstant = false,
        )

        return previous.copy(
            activeClusterIndex = nextClusterIdx,
            activeWordIndex = nextWordIdx,
            activeZoneIndex = 0,
            zone0 = newActiveSlot,
            zone1 = null,
            fadingCluster = nextFading,
            wordStartedClockMs = nowClockMs,
            lastPositionMs = positionMs,
            lastUpdateClockMs = nowClockMs,
            isInstantRebuild = false,
        )
    }

    val wordChanged = nextWordIdx != previous.activeWordIndex
    return previous.copy(
        activeWordIndex = nextWordIdx,
        fadingCluster = activeFading,
        wordStartedClockMs = if (wordChanged) nowClockMs else previous.wordStartedClockMs,
        lastPositionMs = positionMs,
        lastUpdateClockMs = nowClockMs,
        isInstantRebuild = if (wordChanged) false else previous.isInstantRebuild,
    )
}

/**
 * Simple cubic ease-out in `0..1`.
 */
fun easeOutCubic(t: Float): Float {
    val c = t.coerceIn(0f, 1f)
    val inv = 1f - c
    return 1f - inv * inv * inv
}

/**
 * Lively spring overshoot curve (`0.58 -> 1.0`, peak ~1.12) for the current constellation word.
 */
fun constellationWordSpringScale(elapsedMs: Long, reduceMotion: Boolean): Float {
    if (reduceMotion || elapsedMs >= 460L) return 1f
    val t = (elapsedMs.coerceAtLeast(0L) / 460f).coerceIn(0f, 1f)
    val decay = kotlin.math.exp(-5.8f * t)
    val osc = cos(12.2f * t)
    return (1f - 0.42f * decay * osc).coerceIn(0.58f, 1.15f)
}

/**
 * Star pop flare curve (`1.45 -> 1.0`) when a word's star first lights up.
 */
fun constellationStarPopScale(elapsedMs: Long, reduceMotion: Boolean): Float {
    if (reduceMotion || elapsedMs >= 380L) return 1f
    val t = (elapsedMs.coerceAtLeast(0L) / 380f).coerceIn(0f, 1f)
    val decay = kotlin.math.exp(-6.2f * t)
    val osc = cos(9.0f * t)
    return (1f + 0.45f * decay * osc).coerceIn(0.92f, 1.50f)
}

/**
 * Subtle sparkle twist (`18 deg -> 0 deg`) as the current star pops in.
 */
fun constellationStarPopRotationDeg(elapsedMs: Long, reduceMotion: Boolean): Float {
    if (reduceMotion || elapsedMs >= 360L) return 0f
    val t = (elapsedMs.coerceAtLeast(0L) / 360f).coerceIn(0f, 1f)
    return 18f * (1f - easeOutCubic(t))
}

/**
 * Computes unit 4-point sparkle vertices normalized to radius `1f` (precomputable once per canvas).
 */
fun sparkleNormalizedRadius(innerRatio: Float = 0.24f): Float = sqrt(innerRatio)
