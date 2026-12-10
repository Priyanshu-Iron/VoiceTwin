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
    fun shortChunk_sameLength() {
        val fake = FakeModel()
        val y = Watermarker { fake }.apply(sine(100))
        assertEquals(100, y.size)
        assertEquals(320, fake.residualLengths.single())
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
    fun model_receivesMultipleOf320() {
        val fake = FakeModel()
        val w = Watermarker { fake }
        for (n in listOf(1, 479, 480, 481, 24_000, 33_333)) w.apply(sine(n))
        assertTrue(fake.residualLengths.toString(), fake.residualLengths.all { it % 320 == 0 && it > 0 })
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
        assertEquals(16_000, fake.detectLengths.single())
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
}
