package com.voicetwin.speak

import kotlin.math.PI
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LevelsTest {
    private fun tone(n: Int, amp: Float) = FloatArray(n) { amp * sin(2 * PI * 220 * it / 24000).toFloat() }

    @Test
    fun silence_isFlat_oneValuePerWindow() {
        val v = Levels.envelope(FloatArray(24000), 24000, perSecond = 40)
        assertEquals(40, v.size)
        assertTrue(v.all { it == 0f })
    }

    @Test
    fun loudHalf_peaksAtOne_quietHalfLower() {
        val v = Levels.envelope(tone(12000, 0.01f) + tone(12000, 0.5f), 24000, perSecond = 40)
        assertEquals(1f, v.max(), 1e-6f)
        assertTrue(v[5] < 0.5f * v[35])
    }

    @Test
    fun partialLastWindow_counts() {
        assertEquals(41, Levels.envelope(tone(24100, 0.2f), 24000, perSecond = 40).size)
    }

    @Test
    fun empty_isEmpty() {
        assertTrue(Levels.envelope(FloatArray(0), 24000).isEmpty())
    }
}
