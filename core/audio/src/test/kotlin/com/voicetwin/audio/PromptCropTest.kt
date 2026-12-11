package com.voicetwin.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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

    /** Continuous "speech" (a loud tone) with short quiet gaps (word boundaries) at the given seconds. */
    private fun speechWithGaps(seconds: Double, gapsAt: List<Double>, gapMs: Int = 40): FloatArray {
        val x = FloatArray((seconds * 16000).toInt()) { i -> (0.3 * kotlin.math.sin(2 * Math.PI * 180 * i / 16000)).toFloat() }
        for (g in gapsAt) {
            val a = (g * 16000).toInt()
            for (i in a until minOf(x.size, a + gapMs * 16)) x[i] *= 0.01f
        }
        return x
    }

    @Test
    fun oneLongSegment_isCutAtTheQuietestMomentBetween3And6s() {
        // Read without pauses: VAD gives one 13.8 s segment, which pick() cannot use.
        val x = speechWithGaps(14.0, gapsAt = listOf(2.0, 4.6, 7.0))
        val speech = listOf(s(0.1, 13.9))
        assertNull(PromptCrop.pick(speech, x.size))
        val r = PromptCrop.cut(speech, x)!!
        assertEquals(0, r.first) // the first segment's start minus the margin, clamped at 0
        val endSec = (r.last + 1) / 16000.0
        assertTrue("ends in the gap at 4.6 s, got $endSec", endSec in 4.6..4.64)
        assertTrue((r.last - r.first + 1) / 16000.0 in 3.0..6.0)
    }

    @Test
    fun cut_prefersAFittingVadRun() {
        val x = speechWithGaps(12.0, gapsAt = emptyList())
        val speech = listOf(s(1.0, 5.0), s(6.0, 11.5))
        assertEquals(PromptCrop.pick(speech, x.size), PromptCrop.cut(speech, x))
    }

    @Test
    fun cut_tooLittleSpeech_isNull() {
        val x = speechWithGaps(4.0, gapsAt = emptyList())
        assertNull(PromptCrop.cut(listOf(s(1.0, 2.5)), x))
    }

    @Test
    fun candidates_followEachOther_eachEndingInAGap() {
        val x = speechWithGaps(14.0, gapsAt = listOf(2.0, 4.6, 7.0, 9.5, 12.5))
        val c = PromptCrop.candidates(listOf(s(0.1, 13.9)), x)
        assertEquals(3, c.size)
        assertEquals(PromptCrop.cut(listOf(s(0.1, 13.9)), x), c[0])
        for (k in 1 until c.size) assertEquals(c[k - 1].last + 1, c[k].first)
        for (r in c) assertTrue((r.last - r.first + 1) / 16000.0 in 3.0..6.0)
        val ends = c.map { (it.last + 1) / 16000.0 }
        assertTrue("ends at gaps, got $ends", ends[1] in 9.5..9.54 && ends[2] in 12.5..12.54)
    }

    @Test
    fun candidates_skipThePauseBeforeTheNextSpeech() {
        val x = speechWithGaps(14.0, gapsAt = emptyList())
        val speech = listOf(s(0.5, 5.0), s(7.0, 13.5))
        val c = PromptCrop.candidates(speech, x)
        assertEquals(3, c.size) // the first run, then 6.6 s after the pause holds two more
        assertEquals((7.0 * 16000).toInt() - 1600, c[1].first) // starts at the next speech, not in the pause
    }

    @Test
    fun candidates_shortTake_givesWhatFits() {
        val x = speechWithGaps(5.0, gapsAt = emptyList())
        assertEquals(1, PromptCrop.candidates(listOf(s(0.2, 4.8)), x).size)
        assertEquals(emptyList<IntRange>(), PromptCrop.candidates(listOf(s(1.0, 2.5)), FloatArray(16000 * 4)))
    }
}
