package com.voicetwin.audio

import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class PreprocessTest {
    private fun rms(x: FloatArray) = sqrt(x.sumOf { it.toDouble() * it } / x.size).toFloat()

    @Test
    fun speechSpan_addsMarginsAndClamps() {
        assertEquals(14400..65599, Preprocess.speechSpan(listOf(16000 until 32000, 48000 until 64000), 80000))
        assertEquals(0..2099, Preprocess.speechSpan(listOf(500 until 1500), 2100))
        assertEquals(0..1999, Preprocess.speechSpan(listOf(100 until 1900), 2000))
    }

    @Test
    fun normalizeRms_hitsTarget() {
        val x = FloatArray(16000) { (0.02 * sin(it * 0.1)).toFloat() }
        assertEquals(0.1f, rms(Preprocess.normalizeRms(x)), 0.001f)
    }

    @Test
    fun normalizeRms_respectsPeakCeiling() {
        val x = FloatArray(16000) { if (it == 100) 0.5f else 0.001f }
        val y = Preprocess.normalizeRms(x)
        assertEquals(0.99f, y.maxOf { abs(it) }, 1e-4f)
    }

    @Test
    fun normalizeRms_silenceUnchanged() {
        val x = FloatArray(100)
        assertArrayEquals(x, Preprocess.normalizeRms(x), 0f)
    }
}
