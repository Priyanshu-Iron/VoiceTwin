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
}
