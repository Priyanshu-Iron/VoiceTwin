package com.voicetwin.safety

import com.voicetwin.audio.Resampler

/** The 16-bit message every VoiceTwin output carries (AudioSeal payload), MSB first. */
object AppId {
    const val VALUE = 0xA5C3

    fun bits(): LongArray = LongArray(16) { i -> ((VALUE shr (15 - i)) and 1).toLong() }

    fun valueOf(bits: IntArray): Int = bits.fold(0) { acc, b -> (acc shl 1) or (b and 1) }
}

/** The two AudioSeal graphs at 16 kHz. Inputs are always a multiple of [HOP] samples. */
interface WatermarkModel : AutoCloseable {
    /** Generator: the additive watermark for [audio16k] carrying [message] (16 bits as 0/1). */
    fun residual(audio16k: FloatArray, message: LongArray): FloatArray

    /** Detector: per-sample watermark probability (T) and per-bit logits (16 × T). */
    fun detect(audio16k: FloatArray): Pair<FloatArray, Array<FloatArray>>

    companion object {
        const val RATE = 16_000
        const val HOP = 320
    }
}

private fun padToHop(x: FloatArray): FloatArray {
    val rem = x.size % WatermarkModel.HOP
    return if (rem == 0 && x.isNotEmpty()) x else x.copyOf(x.size + (WatermarkModel.HOP - rem))
}

/**
 * Embeds [AppId] into 24 kHz (or any rate) speech: 16 kHz copy → generator residual → residual back
 * to the source rate → added to the ORIGINAL samples → clipped to ±1. Output length == input length.
 */
class Watermarker(model: () -> WatermarkModel) {
    private val model by lazy(model)

    fun apply(chunk: FloatArray, sampleRate: Int = 24_000): FloatArray {
        if (chunk.isEmpty()) return chunk
        val x16 = Resampler.resample(chunk, sampleRate, WatermarkModel.RATE)
        val r16 = model.residual(padToHop(x16), AppId.bits())
        val r = Resampler.resample(r16.copyOf(x16.size), WatermarkModel.RATE, sampleRate)
        return FloatArray(chunk.size) { i ->
            (chunk[i] + (if (i < r.size) r[i] else 0f)).coerceIn(-1f, 1f)
        }
    }
}

data class WatermarkResult(val probability: Float, val message: Int) {
    val isVoiceTwin: Boolean get() = probability > 0.5f && message == AppId.VALUE
}

/** Detects the VoiceTwin watermark in mono audio at any sample rate, in windows of [WINDOW] samples at 16 kHz. */
class WatermarkDetector(model: () -> WatermarkModel) {
    private val model by lazy(model)

    fun detect(samples: FloatArray, sampleRate: Int): WatermarkResult {
        if (samples.isEmpty()) return WatermarkResult(0f, 0)
        val x16 = Resampler.resample(samples, sampleRate, WatermarkModel.RATE)
        var probSum = 0.0
        var count = 0L
        val bitSums = DoubleArray(16)
        var start = 0
        while (start < x16.size) {
            val end = minOf(x16.size, start + WINDOW)
            val (prob, bits) = model.detect(padToHop(x16.copyOfRange(start, end)))
            for (p in prob) probSum += p
            count += prob.size
            for (b in 0 until 16) for (v in bits[b]) bitSums[b] += v.toDouble()
            start = end
        }
        val message = AppId.valueOf(IntArray(16) { if (bitSums[it] > 0) 1 else 0 })
        return WatermarkResult((probSum / count).toFloat(), message)
    }

    companion object {
        /** 30 s at 16 kHz (a multiple of 320). */
        const val WINDOW = 480_000
    }
}
