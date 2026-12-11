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
 * Embeds [AppId] into speech at any rate divisible by 50: the chunk is zero-padded to whole 20 ms
 * frames (480 samples at 24 kHz = 320 at 16 kHz), its 16 kHz copy goes through the generator, and the
 * residual, resampled back, is added to the ORIGINAL samples and clipped to ±1.
 *
 * The padding matters: this AudioSeal export only decodes on its 320-sample grid (measured: a 30-sample
 * shift garbles the message), so every chunk must start on that grid for a stream of chunks to decode
 * as one file. Output length is the input rounded up to whole frames (< 20 ms of added silence).
 */
class Watermarker(model: () -> WatermarkModel) {
    private val model by lazy(model)

    fun apply(chunk: FloatArray, sampleRate: Int = 24_000): FloatArray {
        if (chunk.isEmpty()) return chunk
        require(sampleRate % 50 == 0) { "sample rate $sampleRate is not a whole number of 20 ms frames" }
        val frame = sampleRate / 50
        val padded = chunk.copyOf((chunk.size + frame - 1) / frame * frame)
        val x16 = Resampler.resample(padded, sampleRate, WatermarkModel.RATE)
        val r16 = model.residual(padToHop(x16), AppId.bits())
        val r = Resampler.resample(r16.copyOf(x16.size), WatermarkModel.RATE, sampleRate)
        return FloatArray(padded.size) { i -> (padded[i] + (if (i < r.size) r[i] else 0f)).coerceIn(-1f, 1f) }
    }
}

data class WatermarkResult(val probability: Float, val message: Int) {
    val isVoiceTwin: Boolean get() = probability > 0.5f && message == AppId.VALUE
}

/**
 * Detects the VoiceTwin watermark in mono audio at any sample rate.
 *
 * Files that were trimmed or re-encoded (codec delay) are off the 320-sample grid, so the detector first
 * probes a loud [PROBE]-sample excerpt at offsets 0, [STEP], 2·[STEP]… until [AppId] decodes (measured
 * tolerance ±4 samples), then decodes the whole file from that offset in [WINDOW]-sample windows.
 */
class WatermarkDetector(model: () -> WatermarkModel) {
    private val model by lazy(model)

    fun detect(samples: FloatArray, sampleRate: Int): WatermarkResult {
        if (samples.isEmpty()) return WatermarkResult(0f, 0)
        val x16 = Resampler.resample(samples, sampleRate, WatermarkModel.RATE)
        val start = alignment(x16) ?: 0
        return decode(x16, start)
    }

    /** The start offset (mod 320) at which [AppId] decodes in the probe excerpt, or null. */
    private fun alignment(x16: FloatArray): Int? {
        val probeStart = loudest(x16)
        for (s in 0 until WatermarkModel.HOP step STEP) {
            val from = probeStart + s
            if (from >= x16.size) break
            val (prob, bits) = model.detect(padToHop(x16.copyOfRange(from, minOf(x16.size, from + PROBE))))
            val r = WatermarkResult(prob.average().toFloat(), message(bits.map { b -> b.sum().toDouble() }))
            if (r.isVoiceTwin) return from % WatermarkModel.HOP
        }
        return null
    }

    /** Start of the loudest [PROBE]-sample stretch that still leaves room for every probe offset. */
    private fun loudest(x16: FloatArray): Int {
        val last = x16.size - PROBE - WatermarkModel.HOP
        if (last <= 0) return 0
        val block = WatermarkModel.RATE / 10
        val prefix = DoubleArray(x16.size + 1)
        for (i in x16.indices) prefix[i + 1] = prefix[i] + x16[i] * x16[i]
        var best = 0
        var bestE = -1.0
        var at = 0
        while (at <= last) {
            val e = prefix[at + PROBE] - prefix[at]
            if (e > bestE) { bestE = e; best = at }
            at += block
        }
        return best
    }

    private fun decode(x16: FloatArray, start: Int): WatermarkResult {
        var probSum = 0.0
        var count = 0L
        val bitSums = DoubleArray(16)
        var at = start
        while (at < x16.size) {
            val end = minOf(x16.size, at + WINDOW)
            val (prob, bits) = model.detect(padToHop(x16.copyOfRange(at, end)))
            for (p in prob) probSum += p
            count += prob.size
            for (b in 0 until 16) for (v in bits[b]) bitSums[b] += v.toDouble()
            at = end
        }
        if (count == 0L) return WatermarkResult(0f, 0)
        return WatermarkResult((probSum / count).toFloat(), message(bitSums.toList()))
    }

    private fun message(bitSums: List<Double>) = AppId.valueOf(IntArray(16) { if (bitSums[it] > 0) 1 else 0 })

    companion object {
        /** 30 s at 16 kHz (a multiple of 320). */
        const val WINDOW = 480_000
        /** 3 s probe excerpt for the alignment search. */
        const val PROBE = 48_000
        /** Alignment search step in 16 kHz samples (decoding tolerates about ±4). */
        const val STEP = 4
    }
}
