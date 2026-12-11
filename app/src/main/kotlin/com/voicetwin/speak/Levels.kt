package com.voicetwin.speak

import kotlin.math.pow
import kotlin.math.sqrt

/** Loudness envelopes for the Speak screen's live waveform. Display only: never stored or logged. */
object Levels {
    /** Envelope values per second of audio (one bar every 25 ms). */
    const val PER_SECOND = 40

    /**
     * RMS per window of 1/[perSecond] s (a partial last window counts), scaled so the loudest is 1
     * and lifted by a 0.6 power so quiet syllables still show. Silence stays 0.
     */
    fun envelope(samples: FloatArray, sampleRate: Int, perSecond: Int = PER_SECOND): FloatArray {
        if (samples.isEmpty()) return FloatArray(0)
        val win = (sampleRate / perSecond).coerceAtLeast(1)
        val n = (samples.size + win - 1) / win
        val rms = FloatArray(n) { w ->
            val from = w * win
            val to = minOf(from + win, samples.size)
            var sum = 0.0
            for (i in from until to) sum += samples[i] * samples[i]
            sqrt(sum / (to - from)).toFloat()
        }
        val peak = rms.max()
        if (peak <= 0f) return rms
        return FloatArray(n) { (rms[it] / peak).toDouble().pow(0.6).toFloat() }
    }
}
