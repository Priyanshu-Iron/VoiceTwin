package com.voicetwin.text

import java.text.Normalizer

/** Word-level alignment of a (possibly misrecognised) query into a reference text. */
object WordAlign {
    /**
     * The span of [reference]'s original words that best matches [query]: semi-global word
     * alignment (free start and end in the reference) where a substitution costs the normalised
     * character edit distance of the two words, and an insertion or deletion costs 1.
     */
    fun window(reference: String, query: String): String {
        val refWords = reference.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        val ref = refWords.mapIndexedNotNull { i, w -> norm(w).takeIf { it.isNotEmpty() }?.let { i to it } }
        val q = query.trim().split(Regex("\\s+")).map(::norm).filter { it.isNotEmpty() }
        if (q.isEmpty() || ref.isEmpty()) return reference.trim()

        val m = q.size
        val n = ref.size
        val d = Array(m + 1) { DoubleArray(n + 1) }
        val back = Array(m + 1) { ByteArray(n + 1) }
        for (i in 1..m) { d[i][0] = i.toDouble(); back[i][0] = UP }
        for (i in 1..m) {
            for (j in 1..n) {
                val diag = d[i - 1][j - 1] + wordCost(q[i - 1], ref[j - 1].second)
                val up = d[i - 1][j] + 1.0
                val left = d[i][j - 1] + 1.0
                when {
                    diag <= up && diag <= left -> { d[i][j] = diag; back[i][j] = DIAG }
                    up <= left -> { d[i][j] = up; back[i][j] = UP }
                    else -> { d[i][j] = left; back[i][j] = LEFT }
                }
            }
        }
        var end = 1
        for (j in 1..n) if (d[m][j] < d[m][end]) end = j

        var i = m
        var j = end
        var first = -1
        var last = -1
        while (i > 0) {
            when (back[i][j]) {
                DIAG -> { if (last < 0) last = j - 1; first = j - 1; i--; j-- }
                LEFT -> { if (last < 0) last = j - 1; first = j - 1; j-- }
                else -> i--
            }
        }
        if (first < 0) return reference.trim()
        return refWords.subList(ref[first].first, ref[last].first + 1).joinToString(" ")
    }

    private const val DIAG: Byte = 1
    private const val UP: Byte = 2
    private const val LEFT: Byte = 3

    private fun norm(w: String): String {
        val nfc = Normalizer.normalize(w, Normalizer.Form.NFC).lowercase()
        return nfc.filter { !it.isPunctOrSymbol() }
    }

    private fun Char.isPunctOrSymbol(): Boolean = when (Character.getType(this).toByte()) {
        Character.CONNECTOR_PUNCTUATION, Character.DASH_PUNCTUATION, Character.START_PUNCTUATION,
        Character.END_PUNCTUATION, Character.INITIAL_QUOTE_PUNCTUATION, Character.FINAL_QUOTE_PUNCTUATION,
        Character.OTHER_PUNCTUATION, Character.MATH_SYMBOL, Character.CURRENCY_SYMBOL,
        Character.MODIFIER_SYMBOL, Character.OTHER_SYMBOL -> true
        else -> false
    }

    private fun wordCost(a: String, b: String): Double {
        if (a == b) return 0.0
        var prev = IntArray(b.length + 1) { it }
        var cur = IntArray(b.length + 1)
        for (x in 1..a.length) {
            cur[0] = x
            for (y in 1..b.length) {
                cur[y] = minOf(prev[y - 1] + if (a[x - 1] == b[y - 1]) 0 else 1, prev[y] + 1, cur[y - 1] + 1)
            }
            val t = prev; prev = cur; cur = t
        }
        return prev[b.length].toDouble() / maxOf(a.length, b.length)
    }
}
