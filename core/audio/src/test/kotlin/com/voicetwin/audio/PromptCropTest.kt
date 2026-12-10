package com.voicetwin.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PromptCropTest {
    private fun s(a: Double, b: Double) = (a * 16000).toInt() until (b * 16000).toInt()
    private val len = 16000 * 12

    @Test
    fun singleFittingSegment_withMargins() {
        assertEquals((1.0 * 16000 - 1600).toInt() until (5.0 * 16000 + 1600).toInt(), PromptCrop.pick(listOf(s(1.0, 5.0)), len))
    }

    @Test
    fun twoSegmentsJoined() {
        val r = PromptCrop.pick(listOf(s(1.0, 3.0), s(3.3, 5.3)), len)!!
        assertEquals(16000 - 1600, r.first)
        assertEquals((5.3 * 16000).toInt() + 1600 - 1, r.last)
    }

    @Test
    fun tooLongSegment_isNull() {
        assertNull(PromptCrop.pick(listOf(s(0.5, 9.5)), len))
    }

    @Test
    fun tooShortOnly_isNull() {
        assertNull(PromptCrop.pick(listOf(s(1.0, 2.0)), len))
    }

    @Test
    fun longestValidRunWins() {
        // run A = 1..4.5 (3.7 s with margins); run B = 6..11.4 would be 5.6 s
        val segs = listOf(s(1.0, 4.5), s(6.0, 8.0), s(8.3, 11.4))
        val r = PromptCrop.pick(segs, len)!!
        assertEquals((6.0 * 16000).toInt() - 1600, r.first)
    }

    @Test
    fun runOverMaxIsSplitAtSegments() {
        // three 2.5 s segments: all three = 8.3 s (too long), any two adjacent = 5.4 s
        val segs = listOf(s(0.5, 3.0), s(3.2, 5.7), s(5.9, 8.4))
        val r = PromptCrop.pick(segs, len)!!
        assertEquals((0.5 * 16000).toInt() - 1600, r.first)
        assertEquals((5.7 * 16000).toInt() + 1600 - 1, r.last)
    }

    @Test
    fun clampedAtArrayEnds() {
        val r = PromptCrop.pick(listOf(0 until 4 * 16000), 4 * 16000)!!
        assertEquals(0, r.first)
        assertEquals(4 * 16000 - 1, r.last)
    }

    @Test
    fun empty_isNull() {
        assertNull(PromptCrop.pick(emptyList(), len))
    }
}
