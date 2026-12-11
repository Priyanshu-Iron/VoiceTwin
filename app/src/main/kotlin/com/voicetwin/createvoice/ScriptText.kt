package com.voicetwin.createvoice

import com.voicetwin.safety.ConsentText
import com.voicetwin.text.Sentences

/**
 * The reference text for a take. The speaker reads sentences we showed them, so when the
 * recogniser's transcript confirms every one was read, in order and with nothing much added, the
 * shown text is exact where the transcript has recogniser slips (P2: about 20% CER in Hindi on a
 * real voice). Otherwise the transcript is kept (and the speaker can still edit it on Review).
 */
object ScriptText {
    /** Per-sentence character error rate allowed for a sentence to count as read. */
    const val MAX_SENTENCE_CER = 0.35f

    /** How much longer than the script the transcript may be (extra talking means it isn't the script). */
    const val MAX_EXTRA = 0.15f

    fun choose(script: String, transcript: String): String {
        val t = ConsentText.normalize(transcript).codePoints().toArray()
        val sentences = Sentences.split(script).map { ConsentText.normalize(it).codePoints().toArray() }.filter { it.isNotEmpty() }
        if (sentences.isEmpty() || t.isEmpty()) return transcript
        val scriptLen = sentences.sumOf { it.size } + sentences.size - 1
        if (t.size > scriptLen * (1 + MAX_EXTRA)) return transcript
        var cursor = 0
        for (s in sentences) {
            val (cost, end) = bestWindow(s, t, cursor)
            if (cost > s.size * MAX_SENTENCE_CER) return transcript
            cursor = end
        }
        return script
    }

    /** Lowest edit distance of [s] against any substring of [t] starting at or after [from]; and where it ends. */
    private fun bestWindow(s: IntArray, t: IntArray, from: Int): Pair<Int, Int> {
        val n = t.size - from
        if (n <= 0) return s.size to t.size
        var prev = IntArray(n + 1) // free start anywhere in t[from..]
        var cur = IntArray(n + 1)
        for (i in 1..s.size) {
            cur[0] = i
            for (j in 1..n) {
                val sub = prev[j - 1] + if (s[i - 1] == t[from + j - 1]) 0 else 1
                cur[j] = minOf(sub, prev[j] + 1, cur[j - 1] + 1)
            }
            val tmp = prev; prev = cur; cur = tmp
        }
        var best = 0
        for (j in 1..n) if (prev[j] < prev[best]) best = j
        return prev[best] to from + best
    }
}
