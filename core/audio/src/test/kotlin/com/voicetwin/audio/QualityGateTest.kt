package com.voicetwin.audio

import com.voicetwin.audio.QualityIssue.CLIPPING
import com.voicetwin.audio.QualityIssue.NO_SPEECH
import com.voicetwin.audio.QualityIssue.TOO_NOISY
import com.voicetwin.audio.QualityIssue.TOO_QUIET
import com.voicetwin.audio.QualityIssue.TOO_SHORT
import java.util.Random
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QualityGateTest {
    private val sr = 16000

    /** [lead] s of noise, [speech] s of tone at [speechRms] (+ noise), [tail] s of noise. */
    private fun take(speechRms: Double, noiseRms: Double, speech: Double, lead: Double = 0.5, tail: Double = 0.5): Pair<FloatArray, List<IntRange>> {
        val rnd = Random(1)
        val a = speechRms * sqrt(2.0)
        val n0 = (lead * sr).toInt()
        val n1 = n0 + (speech * sr).toInt()
        val n = n1 + (tail * sr).toInt()
        val x = FloatArray(n) { i ->
            val tone = if (i in n0 until n1) a * sin(2 * PI * 200 * i / sr) else 0.0
            (tone + noiseRms * rnd.nextGaussian()).toFloat()
        }
        return x to listOf(n0 until n1)
    }

    private fun up3(x: FloatArray) = FloatArray(x.size * 3) { x[it / 3] }

    private fun check(x: FloatArray, segs: List<IntRange>, raw: FloatArray = up3(x)) = QualityGate.check(raw, x, segs)

    @Test
    fun cleanSpeech_passes() {
        val (x, s) = take(0.1, 0.001, 4.0)
        val r = check(x, s)
        assertEquals(emptyList<QualityIssue>(), r.issues)
        assertTrue(r.ok)
        assertTrue("snr ${r.snrDb}", r.snrDb in 38f..42f)
        assertEquals(4.0f, r.speechSec, 0.01f)
        assertEquals(-20f, r.speechDbfs, 0.5f)
    }

    @Test
    fun clipped_rejected() {
        val (x, s) = take(0.1, 0.001, 4.0)
        val raw = up3(x)
        for (i in raw.indices step 200) raw[i] = 1.0f // 0.5 %
        val r = check(x, s, raw)
        assertTrue(CLIPPING in r.issues)
        assertEquals(0.005f, r.clippedFraction, 0.0005f)
    }

    @Test
    fun quiet_rejected() {
        val (x, s) = take(0.01, 0.0001, 4.0)
        assertEquals(listOf(TOO_QUIET), check(x, s).issues)
    }

    @Test
    fun noisy_rejected() {
        val (x, s) = take(0.1, 0.0316, 4.0)
        assertEquals(listOf(TOO_NOISY), check(x, s).issues)
    }

    @Test
    fun short_rejected() {
        val (x, s) = take(0.1, 0.001, 2.5)
        assertEquals(listOf(TOO_SHORT), check(x, s).issues)
    }

    @Test
    fun digitalSilence_rejected_noNaN() {
        val x = FloatArray(5 * sr)
        val r = check(x, emptyList())
        assertEquals(listOf(NO_SPEECH), r.issues)
        for (v in listOf(r.snrDb, r.speechDbfs, r.speechSec, r.clippedFraction)) assertTrue("$v", v.isFinite())
    }

    @Test
    fun dcOffset_rejectedTooQuiet() {
        val x = FloatArray(5 * sr) { 0.001f }
        val r = check(x, listOf(8000 until 72000))
        assertTrue(TOO_QUIET in r.issues)
        assertTrue(r.snrDb.isFinite())
    }

    @Test
    fun multipleIssues_allReported() {
        val (x, s) = take(0.01, 0.0001, 2.0)
        val r = check(x, s)
        assertTrue(TOO_QUIET in r.issues && TOO_SHORT in r.issues)
    }

    @Test
    fun shortNoiseOnly_usesQuietestFrames() {
        // No lead/tail: noise floor must come from the quietest frames, not crash or divide by zero.
        val (x, s) = take(0.1, 0.001, 4.0, lead = 0.05, tail = 0.05)
        val r = check(x, s)
        assertTrue(r.snrDb.isFinite())
    }
}
