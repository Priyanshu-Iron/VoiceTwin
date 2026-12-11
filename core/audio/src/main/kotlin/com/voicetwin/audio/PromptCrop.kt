package com.voicetwin.audio

/**
 * Picks the engine prompt inside a take (P0 finding: ZipVoice-family cost grows faster than
 * linearly with reference length, so engines use a 3–6 s slice, not the whole 6–12 s take).
 */
object PromptCrop {
    /**
     * The longest contiguous run of VAD [speech] segments (16 kHz indices, sorted) whose span with
     * [marginMs] margins, clamped to `[0, length16k)`, lasts between [minSec] and [maxSec].
     * Null when no run fits; the caller then uses the whole take.
     */
    fun pick(speech: List<IntRange>, length16k: Int, minSec: Float = 3f, maxSec: Float = 6f, marginMs: Int = 100): IntRange? {
        val segs = speech.filter { !it.isEmpty() }.sortedBy { it.first }
        val margin = 16 * marginMs
        var best: IntRange? = null
        for (i in segs.indices) {
            val a = (segs[i].first - margin).coerceAtLeast(0)
            for (j in i until segs.size) {
                val b = (segs[j].last + margin).coerceAtMost(length16k - 1)
                val sec = (b - a + 1) / 16000f
                if (sec > maxSec) break
                if (sec >= minSec && (best == null || b - a > best.last - best.first)) best = a..b
            }
        }
        return best
    }

    /**
     * The engine prompt for a take: [pick] when a run of VAD segments fits; otherwise (someone who
     * reads without pausing gives one long segment) a cut from the first speech, ending at the
     * quietest 20 ms frame between [minSec] and [maxSec] in, which is usually a gap between words.
     * Null only when there is less than [minSec] of speech span.
     */
    fun cut(speech: List<IntRange>, samples16k: FloatArray, minSec: Float = 3f, maxSec: Float = 6f, marginMs: Int = 100): IntRange? {
        pick(speech, samples16k.size, minSec, maxSec, marginMs)?.let { return it }
        val segs = speech.filter { !it.isEmpty() }.sortedBy { it.first }
        if (segs.isEmpty()) return null
        val margin = 16 * marginMs
        val a = (segs.first().first - margin).coerceAtLeast(0)
        val end = minOf(samples16k.size, segs.last().last + 1 + margin)
        val frame = 320
        val hop = 160
        val from = a + (minSec * 16000).toInt()
        val to = minOf(a + (maxSec * 16000).toInt(), end) - frame
        if (from > to) return null
        var bestAt = from
        var bestEnergy = Double.MAX_VALUE
        var f = from
        while (f <= to) {
            var e = 0.0
            for (i in f until f + frame) e += samples16k[i] * samples16k[i]
            if (e < bestEnergy) { bestEnergy = e; bestAt = f }
            f += hop
        }
        return a until bestAt + frame / 2
    }
}
