package com.voicetwin.safety

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WatermarkerTest {
    /** Residual = constant 0.01; detect returns [prob] everywhere and [message] as ±1 bit logits. */
    private class FakeModel(val prob: Float = 0.9f, val message: Int = AppId.VALUE) : WatermarkModel {
        val residualLengths = mutableListOf<Int>()
        val detectLengths = mutableListOf<Int>()
        var lastMessage: LongArray? = null

        override fun residual(audio16k: FloatArray, message: LongArray): FloatArray {
            residualLengths += audio16k.size
            lastMessage = message
            return FloatArray(audio16k.size) { 0.01f }
        }

        override fun detect(audio16k: FloatArray): Pair<FloatArray, Array<FloatArray>> {
            detectLengths += audio16k.size
            val bits = Array(16) { i ->
                val b = (message shr (15 - i)) and 1
                FloatArray(audio16k.size) { if (b == 1) 1f else -1f }
            }
            return FloatArray(audio16k.size) { prob } to bits
        }

        override fun close() = Unit
    }

    private fun sine(n: Int, amp: Float = 0.5f) = FloatArray(n) { (kotlin.math.sin(it * 0.03) * amp).toFloat() }

    @Test
    fun appIdBits_msbFirst() {
        val bits = AppId.bits()
        assertEquals("1010010111000011", bits.joinToString("") { it.toString() })
        assertEquals(AppId.VALUE, AppId.valueOf(bits.map { it.toInt() }.toIntArray()))
    }

    @Test
    fun apply_addsResidual_sameLength() {
        val fake = FakeModel()
        val x = sine(24_000)
        val y = Watermarker { fake }.apply(x)
        assertEquals(x.size, y.size)
        for (i in 2_000 until 22_000 step 997) assertEquals(x[i] + 0.01f, y[i], 1e-3f)
        assertArrayEquals(AppId.bits(), fake.lastMessage)
    }

    @Test
    fun shortChunk_paddedToOneFrame() {
        val fake = FakeModel()
        val x = sine(100)
        val y = Watermarker { fake }.apply(x)
        assertEquals(480, y.size)
        assertEquals(320, fake.residualLengths.single())
        for (i in 100 until 400) assertEquals(0.01f, y[i], 2e-3f) // the padding carries the watermark too (filter tails at the very end)
    }

    @Test
    fun output_isWholeFrames_soChunksStayOnOneGrid() {
        val fake = FakeModel()
        val w = Watermarker { fake }
        for (n in listOf(1, 479, 480, 481, 33_333)) {
            val y = w.apply(sine(n))
            assertEquals(((n + 479) / 480) * 480, y.size)
        }
        assertEquals(listOf(320, 320, 320, 640, 22_400), fake.residualLengths)
    }

    @Test
    fun emptyChunk_unchanged() {
        val fake = FakeModel()
        assertEquals(0, Watermarker { fake }.apply(FloatArray(0)).size)
        assertTrue(fake.residualLengths.isEmpty())
    }

    @Test
    fun clipsToUnitRange() {
        val y = Watermarker { FakeModel() }.apply(FloatArray(4_800) { 0.999f })
        assertTrue(y.all { it <= 1f && it >= -1f })
    }


    @Test
    fun model_isCreatedOnce() {
        var made = 0
        val w = Watermarker { made++; FakeModel() }
        repeat(3) { w.apply(sine(2_400)) }
        assertEquals(1, made)
    }

    @Test
    fun detect_decodesAppId_andProbability() {
        val r = WatermarkDetector { FakeModel(prob = 0.93f) }.detect(sine(16_000), 16_000)
        assertEquals(0.93f, r.probability, 1e-4f)
        assertEquals(AppId.VALUE, r.message)
        assertTrue(r.isVoiceTwin)
    }

    @Test
    fun detect_wrongBits_isNotVoiceTwin() {
        val r = WatermarkDetector { FakeModel(prob = 0.99f, message = 0x1234) }.detect(sine(16_000), 16_000)
        assertEquals(0x1234, r.message)
        assertFalse(r.isVoiceTwin)
    }

    @Test
    fun detect_lowProbability_isNotVoiceTwin() {
        assertFalse(WatermarkDetector { FakeModel(prob = 0.2f) }.detect(sine(16_000), 16_000).isVoiceTwin)
    }

    @Test
    fun detect_resamplesFrom48k() {
        val fake = FakeModel()
        WatermarkDetector { fake }.detect(sine(48_000), 48_000)
        assertEquals(listOf(16_000, 16_000), fake.detectLengths) // probe at shift 0, then the full pass
    }

    @Test
    fun detect_longAudio_isWindowed_andAveraged() {
        val fake = FakeModel(prob = 0.8f)
        val r = WatermarkDetector { fake }.detect(sine(16_000 * 70), 16_000)
        assertTrue(fake.detectLengths.toString(), fake.detectLengths.size > 1)
        assertTrue(fake.detectLengths.all { it % 320 == 0 && it <= WatermarkDetector.WINDOW })
        assertEquals(0.8f, r.probability, 1e-4f)
        assertEquals(AppId.VALUE, r.message)
    }

    @Test
    fun detect_empty_isNotVoiceTwin() {
        val r = WatermarkDetector { FakeModel() }.detect(FloatArray(0), 16_000)
        assertEquals(0f, r.probability, 0f)
        assertFalse(r.isVoiceTwin)
    }

    /** Decodes AppId only when the window starts on a hidden 320-grid offset (like the real export). */
    private class ShiftSensitiveModel(val offset: Int) : WatermarkModel {
        var runs = 0
        override fun residual(audio16k: FloatArray, message: LongArray) = FloatArray(audio16k.size)
        override fun detect(audio16k: FloatArray): Pair<FloatArray, Array<FloatArray>> {
            runs++
            val start = Math.round(audio16k[0] * 1e6f)
            val msg = if (Math.floorMod(start - offset, 320) <= 2 || Math.floorMod(start - offset, 320) >= 318) AppId.VALUE else 0x1234
            val bits = Array(16) { i -> FloatArray(audio16k.size) { if ((msg shr (15 - i)) and 1 == 1) 1f else -1f } }
            return FloatArray(audio16k.size) { 0.95f } to bits
        }
        override fun close() = Unit
    }

    private fun indexCoded(n: Int) = FloatArray(n) { it * 1e-6f }

    @Test
    fun detect_findsShiftedWatermark() {
        val m = ShiftSensitiveModel(offset = 137)
        val r = WatermarkDetector { m }.detect(indexCoded(16_000 * 5), 16_000)
        assertEquals(AppId.VALUE, r.message)
        assertTrue(r.isVoiceTwin)
    }

    @Test
    fun detect_alignedFile_needsNoSearch() {
        val m = ShiftSensitiveModel(offset = 0)
        assertTrue(WatermarkDetector { m }.detect(indexCoded(16_000 * 5), 16_000).isVoiceTwin)
        assertEquals(2, m.runs) // one probe at shift 0, one full pass
    }

    @Test
    fun detect_noAlignmentMatches_reportsProbabilityButNotVoiceTwin() {
        val r = WatermarkDetector { FakeModel(prob = 0.97f, message = 0x1234) }.detect(sine(16_000 * 4), 16_000)
        assertEquals(0.97f, r.probability, 1e-4f)
        assertFalse(r.isVoiceTwin)
    }
}
