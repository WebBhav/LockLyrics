package com.example.ui.lyrics

import com.example.data.settings.LyricsPage
import com.example.domain.lyrics.LyricLine
import com.example.domain.lyrics.LyricWord
import kotlin.math.hypot
import kotlin.math.min
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConstellationMathTest {

    @Test
    fun `layout is deterministic for same seed and differs for different seeds`() {
        val cluster = ConstellationCluster(
            clusterIndex = 0,
            lineIndex = 3,
            subIndex = 0,
            words = List(6) { i ->
                ConstellationWord("Word$i", startMs = 1_000L + i * 400L, endMs = 1_300L + i * 400L)
            },
            startMs = 1_000L,
            endMs = 3_300L,
        )
        val zone = ConstellationRect(left = 0f, top = 400f, right = 1080f, bottom = 1400f)

        val first = layoutClusterStars(cluster, zone, songKey = "track_a", marginPx = 36f)
        val second = layoutClusterStars(cluster, zone, songKey = "track_a", marginPx = 36f)
        val otherSong = layoutClusterStars(cluster, zone, songKey = "track_b", marginPx = 36f)

        assertEquals(first, second)
        assertNotEquals(first.map { it.x to it.y }, otherSong.map { it.x to it.y })
    }

    @Test
    fun `layout stays inside zone with minimum spacing in portrait 1080x2400`() {
        val density = 3f
        val marginPx = CONSTELLATION_ZONE_MARGIN_DP * density
        val area = ConstellationRect(left = 0f, top = 360f, right = 1080f, bottom = 2340f)
        val zones = computeConstellationZones(area, isLandscape = false, zoneGapPx = 36f)

        val cluster = ConstellationCluster(
            clusterIndex = 0,
            lineIndex = 1,
            subIndex = 0,
            words = List(9) { i ->
                ConstellationWord("Star$i", startMs = i * 350L, endMs = i * 350L + 280L)
            },
            startMs = 0L,
            endMs = 3_080L,
        )

        for (zone in listOf(zones.zone0, zones.zone1)) {
            val inner = zone.inset(marginPx)
            val minSpacing = CONSTELLATION_MIN_DIST_FACTOR * min(zone.width, zone.height)
            val stars = layoutClusterStars(cluster, zone, songKey = "portrait_song", marginPx = marginPx)

            assertEquals(9, stars.size)
            for (star in stars) {
                assertTrue("x=${star.x} outside [${inner.left}, ${inner.right}]", star.x in (inner.left - 0.5f)..(inner.right + 0.5f))
                assertTrue("y=${star.y} outside [${inner.top}, ${inner.bottom}]", star.y in (inner.top - 0.5f)..(inner.bottom + 0.5f))
            }
            for (i in stars.indices) {
                for (j in i + 1 until stars.size) {
                    val d = hypot(stars[j].x - stars[i].x, stars[j].y - stars[i].y)
                    assertTrue(
                        "portrait stars $i and $j distance $d < minSpacing $minSpacing",
                        d >= minSpacing - 1f,
                    )
                }
            }
        }
    }

    @Test
    fun `layout stays inside zone with minimum spacing in landscape 2400x1080`() {
        val density = 3f
        val marginPx = CONSTELLATION_ZONE_MARGIN_DP * density
        // Right half lyric area in landscape (clock lives in left half)
        val area = ConstellationRect(left = 1200f, top = 0f, right = 2340f, bottom = 1040f)
        val zones = computeConstellationZones(area, isLandscape = true, zoneGapPx = 36f)

        assertTrue(zones.zone0.right <= zones.zone1.left)

        val cluster = ConstellationCluster(
            clusterIndex = 0,
            lineIndex = 2,
            subIndex = 0,
            words = List(9) { i ->
                ConstellationWord("Note$i", startMs = i * 350L, endMs = i * 350L + 280L)
            },
            startMs = 0L,
            endMs = 3_080L,
        )

        for (zone in listOf(zones.zone0, zones.zone1)) {
            val inner = zone.inset(marginPx)
            val minSpacing = CONSTELLATION_MIN_DIST_FACTOR * min(zone.width, zone.height)
            val stars = layoutClusterStars(cluster, zone, songKey = "landscape_song", marginPx = marginPx)

            assertEquals(9, stars.size)
            for (star in stars) {
                assertTrue("x=${star.x} outside [${inner.left}, ${inner.right}]", star.x in (inner.left - 0.5f)..(inner.right + 0.5f))
                assertTrue("y=${star.y} outside [${inner.top}, ${inner.bottom}]", star.y in (inner.top - 0.5f)..(inner.bottom + 0.5f))
            }
            for (i in stars.indices) {
                for (j in i + 1 until stars.size) {
                    val d = hypot(stars[j].x - stars[i].x, stars[j].y - stars[i].y)
                    assertTrue(
                        "landscape stars $i and $j distance $d < minSpacing $minSpacing",
                        d >= minSpacing - 1f,
                    )
                }
            }
        }
    }

    @Test
    fun `sub-cluster splitting breaks lines longer than 9 words at longest gap`() {
        // 12 words with a clear 1500 ms pause between word 4 and word 5
        val words = (0 until 12).map { i ->
            val start = if (i < 5) i * 300L else 1_500L + i * 300L
            LyricWord("w$i", startMs = start, endMs = start + 220L)
        }
        val line = LyricLine(timeMs = 0L, text = words.joinToString(" ") { it.text }, words = words)

        val clusters = buildConstellationClusters(listOf(line), maxWordsPerCluster = 9)

        assertEquals(2, clusters.size)
        assertEquals(listOf("w0", "w1", "w2", "w3", "w4"), clusters[0].words.map { it.text })
        assertEquals(listOf("w5", "w6", "w7", "w8", "w9", "w10", "w11"), clusters[1].words.map { it.text })
        assertTrue(clusters.all { it.words.size <= 9 })
    }

    @Test
    fun `edge generation connects sequentially and keeps at most two links per star`() {
        val zone = ConstellationRect(0f, 0f, 1080f, 1000f)
        val cluster = ConstellationCluster(
            clusterIndex = 0,
            lineIndex = 0,
            subIndex = 0,
            words = List(9) { i ->
                ConstellationWord("W$i", startMs = i * 400L, endMs = i * 400L + 300L)
            },
            startMs = 0L,
            endMs = 3_500L,
        )
        val stars = layoutClusterStars(cluster, zone, songKey = "edges_test", marginPx = 36f)
        val edges = generateClusterEdges(stars, songKey = "edges_test", lineIndex = 0, subIndex = 0)

        // Every star i >= 1 has a primary link from i - 1 -> i
        for (i in 1 until stars.size) {
            assertTrue(edges.any { it.fromIndex == i - 1 && it.toIndex == i && !it.isExtra })
            val originatingLinks = edges.count { it.toIndex == i }
            assertTrue("star $i has $originatingLinks links (max 2)", originatingLinks in 1..2)
        }
        // Determinism
        assertEquals(edges, generateClusterEdges(stars, songKey = "edges_test", lineIndex = 0, subIndex = 0))
    }

    @Test
    fun `single constellation replaces previous and fades it out over 400 ms`() {
        val clusters = listOf(
            makeCluster(0, 0, 1_000L, 2_000L),
            makeCluster(1, 1, 2_500L, 3_500L),
            makeCluster(2, 2, 4_000L, 5_000L),
        )

        val s0 = rebuildConstellationState("song", 0, clusters, positionMs = 1_100L, nowClockMs = 1_100L)
        assertEquals(0, s0.activeZoneIndex)
        assertEquals(0, s0.zone0?.clusterIndex)
        assertTrue(s0.zone0?.isActive == true)
        assertNull(s0.zone1)

        // Move to cluster 1 -> single active cluster becomes 1; cluster 0 fades out
        val s1 = advanceConstellationState(s0, "song", 0, clusters, positionMs = 2_600L, isPlaying = true, nowClockMs = 2_600L)
        assertEquals(0, s1.activeZoneIndex)
        assertEquals(1, s1.zone0?.clusterIndex)
        assertTrue(s1.zone0?.isActive == true)
        assertNull(s1.zone1)
        assertNotNull(s1.fadingCluster)
        assertEquals(0, s1.fadingCluster?.clusterIndex)
        assertEquals(2_600L, s1.fadingCluster?.fadeStartClockMs)

        // Move to cluster 2 -> single active cluster becomes 2; cluster 1 fades out
        val s2 = advanceConstellationState(s1, "song", 0, clusters, positionMs = 4_100L, isPlaying = true, nowClockMs = 4_100L)
        assertEquals(2, s2.zone0?.clusterIndex)
        assertNull(s2.zone1)
        assertEquals(1, s2.fadingCluster?.clusterIndex)
        assertEquals(4_100L, s2.fadingCluster?.fadeStartClockMs)

        // After 450 ms, fading cluster clears
        val s2Later = advanceConstellationState(s2, "song", 0, clusters, positionMs = 4_550L, isPlaying = true, nowClockMs = 4_550L)
        assertNull(s2Later.fadingCluster)
    }

    @Test
    fun `page availability returns 3 pages for WORD and 2 pages for LINE or Off`() {
        assertEquals(
            listOf(LyricsPage.LYRICS, LyricsPage.CONSTELLATION, LyricsPage.MUSIC_CARD),
            availableLyricsPages(hasRealWordTiming = true, constellationEnabled = true),
        )
        assertEquals(
            listOf(LyricsPage.LYRICS, LyricsPage.MUSIC_CARD),
            availableLyricsPages(hasRealWordTiming = false, constellationEnabled = true),
        )
        assertEquals(
            listOf(LyricsPage.LYRICS, LyricsPage.MUSIC_CARD),
            availableLyricsPages(hasRealWordTiming = true, constellationEnabled = false),
        )

        val twoPages = availableLyricsPages(hasRealWordTiming = false, constellationEnabled = true)
        val threePages = availableLyricsPages(hasRealWordTiming = true, constellationEnabled = true)

        assertEquals(0, resolvePagerIndex(LyricsPage.CONSTELLATION, twoPages)) // falls back to Lyrics
        assertEquals(1, resolvePagerIndex(LyricsPage.MUSIC_CARD, twoPages))
        assertEquals(2, resolvePagerIndex(LyricsPage.MUSIC_CARD, threePages)) // keeps Music card by kind
        assertEquals(1, resolvePagerIndex(LyricsPage.CONSTELLATION, threePages))
    }

    @Test
    fun `seek rebuild shows only active cluster instantly with no fading chain`() {
        val clusters = listOf(
            makeCluster(0, 0, 1_000L, 2_000L),
            makeCluster(1, 1, 5_000L, 6_000L),
            makeCluster(2, 2, 12_000L, 14_000L),
        )

        val initial = rebuildConstellationState("song", 0, clusters, positionMs = 1_100L, nowClockMs = 1_100L)
        val sought = advanceConstellationState(
            previous = initial,
            songKey = "song",
            offsetMs = 0,
            clusters = clusters,
            positionMs = 12_600L,
            isPlaying = false, // even while paused, seek rebuilds cleanly
            nowClockMs = 1_200L,
        )

        assertTrue(sought.isInstantRebuild)
        assertEquals(2, sought.activeClusterIndex)
        assertEquals(2, sought.zone0?.clusterIndex)
        assertTrue(sought.zone0?.isActive == true)
        assertTrue(sought.zone0?.rebuiltInstant == true)
        assertNull(sought.zone1)
        assertNull(sought.fadingCluster)
    }

    @Test
    fun `random region placement varies per line and stays inside safe area`() {
        val area = ConstellationRect(0f, 360f, 1080f, 2340f)
        val regions = (0 until 6).map { lineIdx ->
            pickRandomConstellationRegion(area, songKey = "wander_song", lineIndex = lineIdx, subIndex = 0)
        }
        for (region in regions) {
            assertTrue(region.containsInside(area))
            assertTrue(region.width > 0f && region.height > 0f)
        }
        val distinctOrigins = regions.map { (it.left.toInt() / 10) to (it.top.toInt() / 10) }.toSet()
        assertTrue("expected varied region placements, got $distinctOrigins", distinctOrigins.size >= 3)
    }

    @Test
    fun `pop scale and rotation helpers animate and settle cleanly`() {
        assertTrue(constellationWordSpringScale(0L, reduceMotion = false) < 0.7f)
        assertEquals(1f, constellationWordSpringScale(500L, reduceMotion = false), 0.001f)
        assertEquals(1f, constellationWordSpringScale(0L, reduceMotion = true), 0.001f)

        assertTrue(constellationStarPopScale(0L, reduceMotion = false) > 1.3f)
        assertEquals(1f, constellationStarPopScale(450L, reduceMotion = false), 0.001f)
        assertEquals(1f, constellationStarPopScale(0L, reduceMotion = true), 0.001f)

        assertTrue(constellationStarPopRotationDeg(0L, reduceMotion = false) > 10f)
        assertEquals(0f, constellationStarPopRotationDeg(400L, reduceMotion = false), 0.001f)
        assertEquals(0f, constellationStarPopRotationDeg(0L, reduceMotion = true), 0.001f)
    }

    @Test
    fun `sky dots are deterministic per song and twinkle alpha stays in range`() {
        val dotsA = generateSkyDots("song_alpha")
        val dotsA2 = generateSkyDots("song_alpha")
        val dotsB = generateSkyDots("song_beta")

        assertEquals(60, dotsA.size)
        assertEquals(dotsA, dotsA2)
        assertNotEquals(dotsA, dotsB)

        for (dot in dotsA) {
            assertTrue(dot.periodSec in 2.0f..6.0f)
            for (t in 0..10) {
                val a = skyDotAlpha(dot, t * 0.6f, twinkleEnabled = true)
                assertTrue("alpha=$a out of [0.15, 0.60]", a in 0.15f..0.60f)
            }
        }
    }

    private fun makeCluster(index: Int, lineIndex: Int, startMs: Long, endMs: Long): ConstellationCluster {
        val mid = (startMs + endMs) / 2L
        return ConstellationCluster(
            clusterIndex = index,
            lineIndex = lineIndex,
            subIndex = 0,
            words = listOf(
                ConstellationWord("a$index", startMs, mid),
                ConstellationWord("b$index", mid, endMs),
            ),
            startMs = startMs,
            endMs = endMs,
        )
    }
}
