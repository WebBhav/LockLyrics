package com.example.ui.lyrics

import android.animation.ValueAnimator
import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.lyrics.LyricLine
import com.example.ui.theme.OutfitFontFamily
import kotlinx.coroutines.isActive
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

private val ColorPastStar = Color(0xFFBBD0FF).copy(alpha = 0.72f)
private val ColorPastLabel = Color(0xFFA9C0FF).copy(alpha = 0.62f)
private val ColorCurrentStar = Color.White
private val ColorEdgeStart = Color(0xFF8FB0FF)
private val ColorEdgeEnd = Color(0xFFC7A6FF)
private val ColorSkyDot = Color(0xFFEAF1FF)
private val ColorPopRingSecondary = Color(0xFFC7A6FF)
private val ColorSpark = Color(0xFFEAF1FF)

private class ConstellationStateHolder {
    var state: ConstellationState = ConstellationState()
    var lastIsActivePage: Boolean = false
}

private class CachedEdgeGeometry(
    val edge: ConstellationEdge,
    val from: Offset,
    val to: Offset,
    val brush: Brush,
)

private class CachedClusterGeometry(
    val zoneIndex: Int,
    val clusterIndex: Int,
    val stars: List<StarPoint>,
    val edges: List<CachedEdgeGeometry>,
    val pastLabels: List<PlacedLabel>,
    val currentLabels: List<PlacedLabel>,
)

private class ConstellationTextCache(
    private val textMeasurer: TextMeasurer,
    private val pastStyle: TextStyle,
    private val currentStyle: TextStyle,
) {
    private val pastLayouts = HashMap<String, TextLayoutResult>(64)
    private val currentLayouts = HashMap<String, TextLayoutResult>(64)

    fun past(word: String): TextLayoutResult {
        return pastLayouts.getOrPut(word) {
            textMeasurer.measure(
                text = word,
                style = pastStyle,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Visible,
                constraints = Constraints(),
            )
        }
    }

    fun current(word: String): TextLayoutResult {
        return currentLayouts.getOrPut(word) {
            textMeasurer.measure(
                text = word,
                style = currentStyle,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Visible,
                constraints = Constraints(),
            )
        }
    }

    fun clear() {
        pastLayouts.clear()
        currentLayouts.clear()
    }
}

/**
 * Single-Canvas Constellation view shown only when the active song has real word timing:
 * - Faint deterministic sky (~60 dots with slow twinkle 2..6 s, alpha 0.15..0.60).
 * - Two reusable zones (portrait: top/bottom; landscape: left/right halves of lyric area).
 * - Clusters of <= 9 words linked with gradient 1 dp lines, 4-point sparkle stars, current ring
 *   with one-shot 600 ms pulse, non-overlapping word labels, tilt parallax up to 10 dp, and
 *   full Reduce Motion + Pause support.
 */
@Composable
fun ConstellationPage(
    songKey: String,
    offsetMs: Int,
    lines: List<LyricLine>,
    effectivePositionMs: Long,
    isPlaying: Boolean,
    isActivePage: Boolean,
    twinkleEnabled: Boolean,
    tiltOffsetState: State<Offset>,
    areaLeftPx: Float,
    areaTopPx: Float,
    areaRightPx: Float,
    areaBottomPx: Float,
    isLandscape: Boolean,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val densityVal = density.density
    val textMeasurer = rememberTextMeasurer()

    val animationsEnabled = remember {
        runCatching { ValueAnimator.areAnimatorsEnabled() }.getOrDefault(true)
    }
    val reduceMotion = !animationsEnabled
    val effectiveTwinkle = twinkleEnabled && !reduceMotion

    val pastStyle = remember {
        TextStyle(
            fontFamily = OutfitFontFamily,
            fontWeight = FontWeight.Medium,
            fontSize = 12.sp,
            color = ColorPastLabel,
            platformStyle = PlatformTextStyle(includeFontPadding = false),
        )
    }
    val currentStyle = remember {
        TextStyle(
            fontFamily = OutfitFontFamily,
            fontWeight = FontWeight.ExtraBold,
            fontSize = 34.sp,
            color = Color.White,
            platformStyle = PlatformTextStyle(includeFontPadding = false),
            shadow = Shadow(
                color = Color.White.copy(alpha = 0.88f),
                offset = Offset.Zero,
                blurRadius = 32f,
            ),
        )
    }

    val textCache = remember(textMeasurer, densityVal, density.fontScale) {
        ConstellationTextCache(textMeasurer, pastStyle, currentStyle)
    }
    LaunchedEffect(songKey) {
        textCache.clear()
    }

    val clusters = remember(songKey, lines) {
        buildConstellationClusters(lines)
    }
    val skyDots = remember(songKey) {
        generateSkyDots(songKey, CONSTELLATION_SKY_DOT_COUNT)
    }

    // Shared animation clock: advances only while playing & visible; freezes completely on pause.
    val animClockMs = remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    val frozenDeltaRef = remember { longArrayOf(0L) }
    val pausedElapsedMs = remember { mutableLongStateOf(0L) }

    LaunchedEffect(isPlaying, isActivePage, reduceMotion) {
        if (!isPlaying || !isActivePage) {
            return@LaunchedEffect
        }
        var prevFrameMs = SystemClock.elapsedRealtime()
        while (isActive) {
            withFrameMillis {
                val now = SystemClock.elapsedRealtime()
                val dt = (now - prevFrameMs).coerceIn(0L, 120L)
                prevFrameMs = now
                animClockMs.longValue = now
                if (!reduceMotion) {
                    pausedElapsedMs.longValue += dt
                }
            }
        }
    }

    val nowClock = animClockMs.longValue
    val holder = remember { ConstellationStateHolder() }
    val switchedOntoPage = isActivePage && !holder.lastIsActivePage
    val cState = remember(
        songKey,
        offsetMs,
        clusters,
        effectivePositionMs,
        isPlaying,
        isActivePage,
        nowClock,
    ) {
        advanceConstellationState(
            previous = holder.state,
            songKey = songKey,
            offsetMs = offsetMs,
            clusters = clusters,
            positionMs = effectivePositionMs,
            isPlaying = isPlaying,
            nowClockMs = if (isPlaying) nowClock else holder.state.lastUpdateClockMs,
            forceRebuild = switchedOntoPage,
        )
    }
    SideEffect {
        holder.state = cState
        holder.lastIsActivePage = isActivePage
        frozenDeltaRef[0] = nowClock
    }

    // Preallocate reusable unit 4-point sparkle Path (zero allocations while drawing)
    val unitSparklePath = remember {
        val inner = 0.24f
        val d = inner * 0.70710677f
        Path().apply {
            moveTo(0f, -1f)
            lineTo(d, -d)
            lineTo(1f, 0f)
            lineTo(d, d)
            lineTo(0f, 1f)
            lineTo(-d, d)
            lineTo(-1f, 0f)
            lineTo(-d, -d)
            close()
        }
    }

    // Cached radial glow brushes per size (centered at Offset.Zero, drawn via translate)
    val currentStarHalfPx = with(density) { (CONSTELLATION_CURRENT_STAR_DP * 0.5f).dp.toPx() }
    val pastStarHalfPx = with(density) { (CONSTELLATION_PAST_STAR_DP * 0.5f).dp.toPx() }
    val ringRadiusPx = with(density) { CONSTELLATION_RING_RADIUS_DP.dp.toPx() }
    val ringMaxRadiusPx = with(density) { CONSTELLATION_RING_PULSE_MAX_RADIUS_DP.dp.toPx() }
    val ringStrokePx = with(density) { CONSTELLATION_RING_STROKE_DP.dp.toPx() }
    val edgeStrokePx = with(density) { CONSTELLATION_EDGE_STROKE_DP.dp.toPx() }
    val zoneMarginPx = with(density) { CONSTELLATION_ZONE_MARGIN_DP.dp.toPx() }
    val maxTiltPx = with(density) { CONSTELLATION_TILT_MAX_DP.dp.toPx() }
    val zoneGapPx = with(density) { 12.dp.toPx() }
    val labelGapPx = with(density) { 8.dp.toPx() }
    val sparkStartDistPx = ringRadiusPx * 0.52f
    val sparkEndDistPx = with(density) { 46.dp.toPx() }
    val sparkBaseRadiusPx = with(density) { 2.4.dp.toPx() }
    val secondaryRingStartPx = ringRadiusPx * 0.68f
    val secondaryRingEndPx = with(density) { 32.dp.toPx() }

    val starGlowRadiusPx = currentStarHalfPx * 3.6f
    val starGlowBrush = remember(starGlowRadiusPx) {
        Brush.radialGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.72f),
                ColorEdgeStart.copy(alpha = 0.34f),
                ColorEdgeEnd.copy(alpha = 0.14f),
                Color.Transparent,
            ),
            center = Offset.Zero,
            radius = starGlowRadiusPx.coerceAtLeast(1f),
        )
    }

    val flashGlowRadiusPx = currentStarHalfPx * 4.4f
    val flashGlowBrush = remember(flashGlowRadiusPx) {
        Brush.radialGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.92f),
                ColorEdgeEnd.copy(alpha = 0.48f),
                ColorEdgeStart.copy(alpha = 0.20f),
                Color.Transparent,
            ),
            center = Offset.Zero,
            radius = flashGlowRadiusPx.coerceAtLeast(1f),
        )
    }

    // Precomputed radial spark unit directions (zero allocations while drawing)
    val sparkCos = remember {
        FloatArray(CONSTELLATION_SPARK_COUNT) { idx ->
            val angle = (2.0 * PI * idx / CONSTELLATION_SPARK_COUNT) + 0.28
            cos(angle).toFloat()
        }
    }
    val sparkSin = remember {
        FloatArray(CONSTELLATION_SPARK_COUNT) { idx ->
            val angle = (2.0 * PI * idx / CONSTELLATION_SPARK_COUNT) + 0.28
            sin(angle).toFloat()
        }
    }

    val ringStrokeStyle = remember(ringStrokePx) {
        Stroke(width = ringStrokePx)
    }

    val secondaryRingStrokeStyle = remember(ringStrokePx) {
        Stroke(width = ringStrokePx * 0.75f)
    }

    val edgeLineStrokeStyle = remember(edgeStrokePx) {
        Stroke(width = edgeStrokePx, cap = StrokeCap.Round)
    }

    // Geometry cache keyed by clusterIndex + safe sky area
    val geometryCache = remember(songKey, areaLeftPx, areaTopPx, areaRightPx, areaBottomPx, isLandscape, densityVal, density.fontScale) {
        HashMap<Long, CachedClusterGeometry>(8)
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .testTag("constellation_page")
            .semantics {
                contentDescription = "Constellation lyrics view"
            },
    ) {
        val fullW = constraints.maxWidth.toFloat().coerceAtLeast(1f)
        val fullH = constraints.maxHeight.toFloat().coerceAtLeast(1f)

        val safeArea = remember(areaLeftPx, areaTopPx, areaRightPx, areaBottomPx, fullW, fullH) {
            ConstellationRect(
                left = areaLeftPx.coerceIn(0f, fullW),
                top = areaTopPx.coerceIn(0f, fullH),
                right = areaRightPx.coerceIn(0f, fullW).coerceAtLeast(areaLeftPx.coerceIn(0f, fullW) + 1f),
                bottom = areaBottomPx.coerceIn(0f, fullH).coerceAtLeast(areaTopPx.coerceIn(0f, fullH) + 1f),
            )
        }
        val zones = remember(safeArea, isLandscape, zoneGapPx) {
            computeConstellationZones(safeArea, isLandscape, zoneGapPx)
        }

        fun getOrBuildGeometry(slotZone: Int, clusterIdx: Int): CachedClusterGeometry? {
            val cluster = clusters.getOrNull(clusterIdx) ?: return null
            val key = (slotZone.toLong() shl 32) or (clusterIdx.toLong() and 0xFFFF_FFFFL)
            geometryCache[key]?.let { return it }

            val clusterRegion = pickRandomConstellationRegion(safeArea, songKey, cluster.lineIndex, cluster.subIndex)
            val stars = layoutClusterStars(cluster, clusterRegion, songKey, zoneMarginPx)
            val rawEdges = generateClusterEdges(stars, songKey, cluster.lineIndex, cluster.subIndex)
            val cachedEdges = rawEdges.mapNotNull { edge ->
                val fromStar = stars.getOrNull(edge.fromIndex) ?: return@mapNotNull null
                val toStar = stars.getOrNull(edge.toIndex) ?: return@mapNotNull null
                val from = Offset(fromStar.x, fromStar.y)
                val to = Offset(toStar.x, toStar.y)
                CachedEdgeGeometry(
                    edge = edge,
                    from = from,
                    to = to,
                    brush = Brush.linearGradient(
                        colors = listOf(ColorEdgeStart, ColorEdgeEnd),
                        start = from,
                        end = to,
                    ),
                )
            }

            val pastSizes = stars.map { star ->
                val layout = textCache.past(star.text)
                LabelSize(layout.size.width.toFloat(), layout.size.height.toFloat())
            }
            val currentSizes = stars.map { star ->
                val layout = textCache.current(star.text)
                LabelSize(layout.size.width.toFloat(), layout.size.height.toFloat())
            }
            val pastOffsets = List(stars.size) { pastStarHalfPx + labelGapPx }
            val currentOffsets = List(stars.size) { ringRadiusPx + labelGapPx + 4f }

            // Place labels within the full safe area so large current words near cluster edges stay crisp inside screen
            val pastLabels = placeClusterLabels(stars, pastSizes, safeArea, pastOffsets, paddingPx = labelGapPx * 0.6f)
            val currentLabels = placeClusterLabels(stars, currentSizes, safeArea, currentOffsets, paddingPx = labelGapPx * 0.7f)

            val built = CachedClusterGeometry(
                zoneIndex = slotZone,
                clusterIndex = clusterIdx,
                stars = stars,
                edges = cachedEdges,
                pastLabels = pastLabels,
                currentLabels = currentLabels,
            )
            if (geometryCache.size > 16) geometryCache.clear()
            geometryCache[key] = built
            return built
        }

        // Warm caches outside draw pass for the single active constellation and outgoing fading one
        val activeGeo = cState.zone0?.let { getOrBuildGeometry(0, it.clusterIndex) }
        val fadingGeo = cState.fadingCluster?.let { getOrBuildGeometry(it.zoneIndex, it.clusterIndex) }

        val areaW = safeArea.width
        val areaH = safeArea.height
        val areaL = safeArea.left
        val areaT = safeArea.top

        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .testTag("constellation_canvas"),
        ) {
            val timeSec = pausedElapsedMs.longValue / 1000f

            // Layer 1: Faint sky (~60 tiny dots with slow twinkle; fixed per song)
            for (i in skyDots.indices) {
                val dot = skyDots[i]
                val dotAlpha = skyDotAlpha(dot, timeSec, effectiveTwinkle)
                val cx = areaL + dot.nx * areaW
                val cy = areaT + dot.ny * areaH
                drawCircle(
                    color = ColorSkyDot,
                    radius = dot.radiusDp * densityVal,
                    center = Offset(cx, cy),
                    alpha = dotAlpha,
                )
            }

            // Layer 2: Star clusters shifted by tilt parallax (up to 10 dp)
            val tilt = tiltOffsetState.value
            val shiftX = tilt.x * maxTiltPx
            val shiftY = tilt.y * maxTiltPx
            val clockNow = if (isPlaying) animClockMs.longValue else cState.lastUpdateClockMs
            var starsDrawn = 0

            translate(left = shiftX, top = shiftY) {
                // Fading-out outgoing constellation (400 ms smooth fade as the new random one appears)
                val fading = cState.fadingCluster
                if (fading != null && fadingGeo != null) {
                    val elapsedFade = (clockNow - fading.fadeStartClockMs).coerceAtLeast(0L)
                    val fadeAlpha = if (reduceMotion) {
                        0f
                    } else {
                        (0.65f * (1f - elapsedFade.toFloat() / CONSTELLATION_CLUSTER_FADE_OUT_MS)).coerceIn(0f, 0.65f)
                    }
                    if (fadeAlpha > 0.01f) {
                        starsDrawn = drawCluster(
                            geometry = fadingGeo,
                            litCount = fadingGeo.stars.size,
                            currentStarIdx = -1,
                            clusterAlpha = fadeAlpha,
                            effectivePositionMs = effectivePositionMs,
                            isInstant = true,
                            reduceMotion = reduceMotion,
                            wordElapsedMs = 10_000L,
                            maxStarsRemaining = CONSTELLATION_MAX_STARS_ON_SCREEN - starsDrawn,
                            sparklePath = unitSparklePath,
                            pastStarHalfPx = pastStarHalfPx,
                            currentStarHalfPx = currentStarHalfPx,
                            ringRadiusPx = ringRadiusPx,
                            ringMaxRadiusPx = ringMaxRadiusPx,
                            secondaryRingStartPx = secondaryRingStartPx,
                            secondaryRingEndPx = secondaryRingEndPx,
                            ringStroke = ringStrokeStyle,
                            secondaryRingStroke = secondaryRingStrokeStyle,
                            edgeStroke = edgeLineStrokeStyle,
                            starGlowBrush = starGlowBrush,
                            starGlowRadiusPx = starGlowRadiusPx,
                            flashGlowBrush = flashGlowBrush,
                            flashGlowRadiusPx = flashGlowRadiusPx,
                            sparkCos = sparkCos,
                            sparkSin = sparkSin,
                            sparkStartDistPx = sparkStartDistPx,
                            sparkEndDistPx = sparkEndDistPx,
                            sparkBaseRadiusPx = sparkBaseRadiusPx,
                            textCache = textCache,
                        )
                    }
                }

                // Single active constellation on screen
                val activeSlot = cState.zone0
                if (activeSlot != null && activeGeo != null && starsDrawn < CONSTELLATION_MAX_STARS_ON_SCREEN) {
                    val litCount = if (cState.activeWordIndex >= 0) {
                        (cState.activeWordIndex + 1).coerceAtMost(activeGeo.stars.size)
                    } else {
                        0
                    }
                    val wordElapsed = (clockNow - cState.wordStartedClockMs).coerceAtLeast(0L)
                    drawCluster(
                        geometry = activeGeo,
                        litCount = litCount,
                        currentStarIdx = cState.activeWordIndex,
                        clusterAlpha = 1f,
                        effectivePositionMs = effectivePositionMs,
                        isInstant = activeSlot.rebuiltInstant || cState.isInstantRebuild || reduceMotion,
                        reduceMotion = reduceMotion,
                        wordElapsedMs = wordElapsed,
                        maxStarsRemaining = CONSTELLATION_MAX_STARS_ON_SCREEN - starsDrawn,
                        sparklePath = unitSparklePath,
                        pastStarHalfPx = pastStarHalfPx,
                        currentStarHalfPx = currentStarHalfPx,
                        ringRadiusPx = ringRadiusPx,
                        ringMaxRadiusPx = ringMaxRadiusPx,
                        secondaryRingStartPx = secondaryRingStartPx,
                        secondaryRingEndPx = secondaryRingEndPx,
                        ringStroke = ringStrokeStyle,
                        secondaryRingStroke = secondaryRingStrokeStyle,
                        edgeStroke = edgeLineStrokeStyle,
                        starGlowBrush = starGlowBrush,
                        starGlowRadiusPx = starGlowRadiusPx,
                        flashGlowBrush = flashGlowBrush,
                        flashGlowRadiusPx = flashGlowRadiusPx,
                        sparkCos = sparkCos,
                        sparkSin = sparkSin,
                        sparkStartDistPx = sparkStartDistPx,
                        sparkEndDistPx = sparkEndDistPx,
                        sparkBaseRadiusPx = sparkBaseRadiusPx,
                        textCache = textCache,
                    )
                }
            }
        }
    }
}

private fun DrawScope.drawCluster(
    geometry: CachedClusterGeometry,
    litCount: Int,
    currentStarIdx: Int,
    clusterAlpha: Float,
    effectivePositionMs: Long,
    isInstant: Boolean,
    reduceMotion: Boolean,
    wordElapsedMs: Long,
    maxStarsRemaining: Int,
    sparklePath: Path,
    pastStarHalfPx: Float,
    currentStarHalfPx: Float,
    ringRadiusPx: Float,
    ringMaxRadiusPx: Float,
    secondaryRingStartPx: Float,
    secondaryRingEndPx: Float,
    ringStroke: Stroke,
    secondaryRingStroke: Stroke,
    edgeStroke: Stroke,
    starGlowBrush: Brush,
    starGlowRadiusPx: Float,
    flashGlowBrush: Brush,
    flashGlowRadiusPx: Float,
    sparkCos: FloatArray,
    sparkSin: FloatArray,
    sparkStartDistPx: Float,
    sparkEndDistPx: Float,
    sparkBaseRadiusPx: Float,
    textCache: ConstellationTextCache,
): Int {
    if (litCount <= 0 || maxStarsRemaining <= 0) return 0
    val safeLit = litCount.coerceAtMost(geometry.stars.size).coerceAtMost(maxStarsRemaining)

    // 1. Constellation edges (1 dp, alpha 0.55, gradient #8FB0FF -> #C7A6FF, 220 ms ease-out grow)
    val edgeAlpha = 0.55f * clusterAlpha
    for (i in geometry.edges.indices) {
        val edgeGeo = geometry.edges[i]
        val e = edgeGeo.edge
        if (e.fromIndex >= safeLit || e.toIndex >= safeLit) continue

        val progress = if (isInstant || reduceMotion) {
            1f
        } else {
            easeOutCubic((effectivePositionMs - e.startMs).coerceAtLeast(0L).toFloat() / CONSTELLATION_LINE_GROW_MS)
        }
        if (progress <= 0.005f) continue

        val endX = edgeGeo.from.x + (edgeGeo.to.x - edgeGeo.from.x) * progress
        val endY = edgeGeo.from.y + (edgeGeo.to.y - edgeGeo.from.y) * progress
        drawLine(
            brush = edgeGeo.brush,
            start = edgeGeo.from,
            end = Offset(endX, endY),
            strokeWidth = edgeStroke.width,
            cap = StrokeCap.Round,
            alpha = edgeAlpha,
        )
    }

    // 2. Stars (past: subtle 7.5 dp #BBD0FF; current: bold 26 dp white + bloom + double shockwave + sparks + pop twist)
    for (i in 0 until safeLit) {
        val star = geometry.stars[i]
        val isCurrent = i == currentStarIdx
        if (isCurrent) {
            val showPopFx = !isInstant && !reduceMotion

            // Persistent radial glow halo
            translate(left = star.x, top = star.y) {
                drawCircle(
                    brush = starGlowBrush,
                    radius = starGlowRadiusPx,
                    center = Offset.Zero,
                    alpha = clusterAlpha,
                )
            }

            // Brief bright flash bloom when the word pops (320 ms)
            if (showPopFx && wordElapsedMs in 0L until CONSTELLATION_FLASH_HALO_MS) {
                val fp = easeOutCubic(wordElapsedMs.toFloat() / CONSTELLATION_FLASH_HALO_MS)
                val flashAlpha = ((1f - fp) * 0.85f * clusterAlpha).coerceIn(0f, 1f)
                translate(left = star.x, top = star.y) {
                    drawCircle(
                        brush = flashGlowBrush,
                        radius = flashGlowRadiusPx * (0.65f + 0.35f * fp),
                        center = Offset.Zero,
                        alpha = flashAlpha,
                    )
                }
            }

            // Secondary lavender shockwave ring (480 ms)
            if (showPopFx && wordElapsedMs in 0L until 480L) {
                val sp = easeOutCubic(wordElapsedMs.toFloat() / 480f)
                val sr = secondaryRingStartPx + (secondaryRingEndPx - secondaryRingStartPx) * sp
                val sAlpha = ((1f - sp) * 0.62f * clusterAlpha).coerceIn(0f, 1f)
                drawCircle(
                    color = ColorPopRingSecondary,
                    radius = sr,
                    center = Offset(star.x, star.y),
                    alpha = sAlpha,
                    style = secondaryRingStroke,
                )
            }

            // Primary crisp expanding shockwave ring (21 dp -> 38 dp over 650 ms)
            if (showPopFx && wordElapsedMs in 0L until CONSTELLATION_RING_PULSE_MS) {
                val p = easeOutCubic(wordElapsedMs.toFloat() / CONSTELLATION_RING_PULSE_MS)
                val pulseR = ringRadiusPx + (ringMaxRadiusPx - ringRadiusPx) * p
                val pulseAlpha = ((1f - p) * 0.85f * clusterAlpha).coerceIn(0f, 1f)
                drawCircle(
                    color = Color.White,
                    radius = pulseR,
                    center = Offset(star.x, star.y),
                    alpha = pulseAlpha,
                    style = ringStroke,
                )
            }

            // 8 radial pop sparks bursting outward over 520 ms (zero allocations)
            if (showPopFx && wordElapsedMs in 0L until CONSTELLATION_SPARK_BURST_MS) {
                val bp = easeOutCubic(wordElapsedMs.toFloat() / CONSTELLATION_SPARK_BURST_MS)
                val dist = sparkStartDistPx + (sparkEndDistPx - sparkStartDistPx) * bp
                val sparkAlpha = ((1f - bp) * 0.90f * clusterAlpha).coerceIn(0f, 1f)
                val sparkR = sparkBaseRadiusPx * (1f - 0.55f * bp)
                for (sIdx in sparkCos.indices) {
                    val sx = star.x + sparkCos[sIdx] * dist
                    val sy = star.y + sparkSin[sIdx] * dist
                    drawCircle(
                        color = ColorSpark,
                        radius = sparkR,
                        center = Offset(sx, sy),
                        alpha = sparkAlpha,
                    )
                }
            }

            // Persistent ring around the current star (radius 21 dp, stroke 1.8 dp, alpha 0.90)
            drawCircle(
                color = Color.White,
                radius = ringRadiusPx,
                center = Offset(star.x, star.y),
                alpha = 0.90f * clusterAlpha,
                style = ringStroke,
            )

            // Current 26 dp 4-point sparkle with pop flare (1.45 -> 1.0) and subtle twist (18 deg -> 0)
            val starScale = currentStarHalfPx * if (showPopFx) {
                constellationStarPopScale(wordElapsedMs, reduceMotion = false)
            } else {
                1f
            }
            val starRotDeg = if (showPopFx) {
                constellationStarPopRotationDeg(wordElapsedMs, reduceMotion = false)
            } else {
                0f
            }
            withTransform({
                translate(left = star.x, top = star.y)
                rotate(degrees = starRotDeg, pivot = Offset.Zero)
                scale(scaleX = starScale, scaleY = starScale, pivot = Offset.Zero)
            }) {
                drawPath(
                    path = sparklePath,
                    color = ColorCurrentStar,
                    alpha = clusterAlpha,
                )
            }
        } else {
            // Past 7.5 dp 4-point sparkle (subtler so current word dominates)
            withTransform({
                translate(left = star.x, top = star.y)
                scale(scaleX = pastStarHalfPx, scaleY = pastStarHalfPx, pivot = Offset.Zero)
            }) {
                drawPath(
                    path = sparklePath,
                    color = ColorPastStar,
                    alpha = clusterAlpha,
                )
            }
        }
    }

    // 3. Cached word labels (past: 13 sp SemiBold #A9C0FF@85%; current: 24 sp ExtraBold white + spring)
    for (i in 0 until safeLit) {
        val star = geometry.stars[i]
        val isCurrent = i == currentStarIdx
        if (isCurrent) {
            val placed = geometry.currentLabels.getOrNull(i) ?: continue
            val layout = textCache.current(star.text)
            val springScale = if (isInstant || reduceMotion) {
                1f
            } else {
                constellationWordSpringScale(wordElapsedMs, reduceMotion = false)
            }
            val cx = (placed.rect.left + placed.rect.right) * 0.5f
            val cy = (placed.rect.top + placed.rect.bottom) * 0.5f
            withTransform({
                scale(scaleX = springScale, scaleY = springScale, pivot = Offset(cx, cy))
            }) {
                drawText(
                    textLayoutResult = layout,
                    topLeft = Offset(placed.rect.left, placed.rect.top),
                    alpha = clusterAlpha,
                )
            }
        } else {
            val placed = geometry.pastLabels.getOrNull(i) ?: continue
            val layout = textCache.past(star.text)
            drawText(
                textLayoutResult = layout,
                topLeft = Offset(placed.rect.left, placed.rect.top),
                alpha = clusterAlpha,
            )
        }
    }

    return safeLit
}
