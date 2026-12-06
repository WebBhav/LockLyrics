package com.example.ui.lyrics

import kotlin.math.atan2
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EdgeGlowMathTest {

    @Test
    fun `portrait 1080x2400 requires at least 151 degrees to always span two sides`() {
        val deg = minArcDegrees(1080f, 2400f)
        val expectedLongestSide = Math.toDegrees(2.0 * atan2(2400.0, 1080.0)).toFloat()
        assertEquals(expectedLongestSide + 20f, deg, 0.05f)
        assertTrue("Expected >= 151 deg for 1080x2400, got $deg", deg >= 151f)
        assertTrue("Expected < 153 deg for 1080x2400, got $deg", deg < 153f)
    }

    @Test
    fun `landscape 2400x1080 is symmetric with portrait`() {
        assertEquals(minArcDegrees(1080f, 2400f), minArcDegrees(2400f, 1080f), 0.001f)
    }

    @Test
    fun `square screen returns 90 plus 20 degrees`() {
        assertEquals(110f, minArcDegrees(1000f, 1000f), 0.05f)
    }

    @Test
    fun `ultra tall screen exceeds longest side angle by 20 degrees`() {
        val deg = minArcDegrees(900f, 2400f)
        val longestSide = Math.toDegrees(2.0 * atan2(2400.0, 900.0)).toFloat()
        assertEquals(longestSide + 20f, deg, 0.05f)
        assertTrue(deg > 158f)
    }

    @Test
    fun `non positive dimensions return safe fallback arc`() {
        assertTrue(minArcDegrees(0f, 2400f) >= 150f)
        assertTrue(minArcDegrees(1080f, -10f) >= 150f)
    }
}
