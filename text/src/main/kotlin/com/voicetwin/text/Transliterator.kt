package com.voicetwin.text

/** Roman-script (Hinglish) word → Devanagari. Pluggable so a better model can replace the rules. */
fun interface Transliterator {
    fun toDevanagari(word: String): String
}

/**
 * ITRANS-style rules tuned for casual Hinglish spelling:
 * - greedy longest match over consonant and vowel units;
 * - halant between consonants; `n` before a stop becomes anusvara;
 * - word-final `a` → `ा` and final `i` → `ी` ("kya" क्या, "bhi" भी).
 * [overrides] (from the Hinglish lexicon) win over the rules.
 */
class ItransTransliterator(private val overrides: Map<String, String> = emptyMap()) : Transliterator {
    override fun toDevanagari(word: String): String {
        val lower = word.lowercase()
        overrides[lower]?.let { return it }
        if (lower.isEmpty() || !lower.all { it in 'a'..'z' }) return word
        return rules(lower)
    }

    private sealed interface Unit {
        data class C(val deva: String, val roman: String) : Unit
        data class V(val independent: String, val matra: String, val roman: String) : Unit
    }

    private fun units(w: String): List<Unit> {
        val out = mutableListOf<Unit>()
        var i = 0
        outer@ while (i < w.length) {
            for (len in 3 downTo 1) {
                if (i + len > w.length) continue
                val s = w.substring(i, i + len)
                VOWELS[s]?.let { (ind, m) -> out += Unit.V(ind, m, s); i += len; continue@outer }
                CONSONANTS[s]?.let { out += Unit.C(it, s); i += len; continue@outer }
            }
            i++ // unknown letter: skip
        }
        return out
    }

    private fun rules(w: String): String {
        val u = units(w)
        val sb = StringBuilder()
        for ((k, unit) in u.withIndex()) {
            val prev = u.getOrNull(k - 1)
            val next = u.getOrNull(k + 1)
            val last = k == u.lastIndex
            when (unit) {
                is Unit.C -> {
                    if (unit.roman == "n" && prev is Unit.V && next is Unit.C && next.roman.first() in STOPS) {
                        sb.append('ं')
                        continue
                    }
                    if (prev is Unit.C && !(prev.roman == "n" && sb.endsWith("ं"))) sb.append('्')
                    sb.append(unit.deva)
                }
                is Unit.V -> {
                    val afterConsonant = prev is Unit.C
                    val v = when {
                        last && afterConsonant && unit.roman == "a" -> VOWELS.getValue("aa")
                        last && unit.roman == "i" -> VOWELS.getValue("ii")
                        else -> unit.independent to unit.matra
                    }
                    sb.append(if (afterConsonant) v.second else v.first)
                }
            }
        }
        return sb.toString()
    }

    companion object {
        private const val STOPS = "kgcjtdpbsh"

        private val VOWELS: Map<String, Pair<String, String>> = mapOf(
            "aa" to ("आ" to "ा"), "a" to ("अ" to ""),
            "ii" to ("ई" to "ी"), "ee" to ("ई" to "ी"), "i" to ("इ" to "ि"),
            "uu" to ("ऊ" to "ू"), "oo" to ("ऊ" to "ू"), "u" to ("उ" to "ु"),
            "ai" to ("ऐ" to "ै"), "au" to ("औ" to "ौ"), "e" to ("ए" to "े"), "o" to ("ओ" to "ो"),
        )

        private val CONSONANTS: Map<String, String> = mapOf(
            "chh" to "छ", "cch" to "च्छ", "shh" to "ष",
            "kh" to "ख", "gh" to "घ", "ch" to "च", "jh" to "झ", "th" to "थ", "dh" to "ध",
            "ph" to "फ", "bh" to "भ", "sh" to "श",
            "k" to "क", "g" to "ग", "c" to "क", "j" to "ज", "t" to "त", "d" to "द", "n" to "न",
            "p" to "प", "b" to "ब", "m" to "म", "y" to "य", "r" to "र", "l" to "ल", "v" to "व",
            "w" to "व", "s" to "स", "h" to "ह", "f" to "फ़", "z" to "ज़", "q" to "क़", "x" to "क्स",
        )

        /** Rules plus the bundled Hinglish lexicon's spellings. */
        fun default(): ItransTransliterator = ItransTransliterator(HinglishLexicon.spellings)
    }
}
