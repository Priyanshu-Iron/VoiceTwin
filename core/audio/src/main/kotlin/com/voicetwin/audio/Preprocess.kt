package com.voicetwin.audio

import kotlin.math.abs
import kotlin.math.sqrt

object Preprocess {
    /**
     * One contiguous span from the first speech start to the last speech end, widened by
     * [marginMs] at 16 kHz and clamped to the clip. Internal pauses are kept.
     */
    fun speechSpan(speech: List<IntRange>, length16k: Int, marginMs: Int = 100): IntRange {
        val segs = speech.filter { !it.isEmpty() }
        require(segs.isNotEmpty()) { "no speech" }
        val margin = 16 * marginMs
        val start = (segs.minOf { it.first } - margin).coerceAtLeast(0)
        val end = (segs.maxOf { it.last } + margin).coerceAtMost(length16k - 1)
        return start..end
    }

    /** Gain to RMS [target], reduced if that would push the peak above [peakCeiling]. */
    fun normalizeRms(x: FloatArray, target: Float = 0.1f, peakCeiling: Float = 0.99f): FloatArray {
        if (x.isEmpty()) return x.copyOf()
        val rms = sqrt(x.sumOf { it.toDouble() * it } / x.size)
        if (rms == 0.0) return x.copyOf()
        val peak = x.maxOf { abs(it) }.toDouble()
        val gain = minOf(target / rms, peakCeiling / peak)
        return FloatArray(x.size) { (x[it] * gain).toFloat() }
    }
}
