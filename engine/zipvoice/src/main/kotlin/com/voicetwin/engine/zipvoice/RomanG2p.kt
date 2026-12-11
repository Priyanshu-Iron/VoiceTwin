package com.voicetwin.engine.zipvoice

/**
 * Spelling-to-sound rules for words the English lexicon lacks: mostly Indian names and Hindi typed
 * in Latin letters (Priyanshu, mera naam, accha). Without them sherpa-onnx skips such words.
 * The rules follow the usual Indian romanisation: aa/ee/oo long, a/i/u short, final a/i/u long,
 * kh/gh/th/dh/bh/ph without the aspiration the English model does not have.
 */
internal object RomanG2p {
    const val STRESS = "ˈ"

    private val VOWELS = listOf(
        "aa" to "ɑː", "ai" to "aɪ", "au" to "ɔː", "ee" to "iː", "ii" to "iː", "oo" to "uː", "uu" to "uː",
        "ei" to "eɪ", "ey" to "eɪ", "ou" to "oʊ",
    )
    private val SHORT = mapOf('a' to "ə", 'i' to "ɪ", 'u' to "ʊ", 'e' to "eɪ", 'o' to "oʊ")
    private val FINAL = mapOf('a' to "ɑː", 'i' to "iː", 'u' to "uː", 'e' to "eɪ", 'o' to "oʊ")
    private val CONSONANTS = listOf(
        "chh" to "tʃ", "ch" to "tʃ", "sh" to "ʃ", "kh" to "k", "gh" to "ɡ", "th" to "t", "dh" to "d",
        "ph" to "f", "bh" to "b", "jh" to "dʒ", "ck" to "k", "qu" to "kw",
        "b" to "b", "c" to "k", "d" to "d", "f" to "f", "g" to "ɡ", "h" to "h", "j" to "dʒ", "k" to "k",
        "l" to "l", "m" to "m", "n" to "n", "p" to "p", "q" to "k", "r" to "ɹ", "s" to "s", "t" to "t",
        "v" to "v", "w" to "w", "x" to "ks", "z" to "z",
    )

    /** Every sound [sounds] can return, each one model token. */
    val ALL: List<String> = (VOWELS.map { it.second } + SHORT.values + FINAL.values + CONSONANTS.map { it.second } + listOf("j", "ʌ", "ɪ", "iː"))
        .flatMap { s -> s.map { it.toString() } }
        .plus(STRESS)
        .distinct()
        .sorted()

    /** The sounds of [word], one model token each, with the stress mark before the first vowel. */
    fun sounds(word: String): List<String> {
        val w = word.lowercase().filter { it in 'a'..'z' }
        val out = StringBuilder()
        var stressed = false
        fun vowel(ph: String) {
            if (!stressed) { out.append(STRESS); stressed = true }
            out.append(ph)
        }
        var i = 0
        while (i < w.length) {
            val c = w[i]
            if (i + 1 < w.length && w[i + 1] == c && c !in "aeiouy") { i++; continue } // kk, ll, ss: one sound
            if (c == 'y') {
                val vowelNext = i + 1 < w.length && w[i + 1] in "aeiou"
                if (vowelNext || i == 0) out.append('j') else vowel(if (i == w.lastIndex) "iː" else "ɪ")
                i++
                continue
            }
            val long = VOWELS.firstOrNull { w.startsWith(it.first, i) }
            if (long != null) { vowel(long.second); i += long.first.length; continue }
            if (c in SHORT) {
                // Last vowel of the word, also before a silent final h (shah): long.
                val last = i == w.lastIndex || (i == w.lastIndex - 1 && w.last() == 'h')
                vowel(
                    when {
                        last && i > 0 -> FINAL.getValue(c)
                        c == 'a' && !stressed -> "ʌ"
                        else -> SHORT.getValue(c)
                    },
                )
                i++
                continue
            }
            val (g, ph) = CONSONANTS.first { w.startsWith(it.first, i) }
            if (!(g == "h" && i == w.lastIndex && i > 0)) out.append(ph) // final h is silent: shah
            i += g.length
        }
        return out.map { it.toString() }
    }
}
