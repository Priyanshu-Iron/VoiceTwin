package com.voicetwin.safety

import java.text.Normalizer
import kotlin.math.sqrt

/** Text normalisation for consent matching: NFC, lowercase, nukta/chandrabindu folding, no punctuation. */
object ConsentText {
    private const val NUKTA = '़'
    private const val CHANDRABINDU = 'ँ'
    private const val ANUSVARA = 'ं'

    fun normalize(s: String): String {
        // NFC decomposes the precomposed nukta letters U+0958..U+095F (composition exclusions),
        // so dropping U+093C afterwards folds them all.
        val nfc = Normalizer.normalize(s, Normalizer.Form.NFC).lowercase()
        val sb = StringBuilder(nfc.length)
        for (ch in nfc) {
            when {
                ch == NUKTA -> Unit
                ch == CHANDRABINDU -> sb.append(ANUSVARA)
                ch.isPunctuationOrSymbol() -> sb.append(' ')
                else -> sb.append(ch)
            }
        }
        return sb.toString().replace(Regex("\\s+"), " ").trim()
    }

    private fun Char.isPunctuationOrSymbol(): Boolean = when (Character.getType(this).toByte()) {
        Character.CONNECTOR_PUNCTUATION, Character.DASH_PUNCTUATION, Character.START_PUNCTUATION,
        Character.END_PUNCTUATION, Character.INITIAL_QUOTE_PUNCTUATION, Character.FINAL_QUOTE_PUNCTUATION,
        Character.OTHER_PUNCTUATION, Character.MATH_SYMBOL, Character.CURRENCY_SYMBOL,
        Character.MODIFIER_SYMBOL, Character.OTHER_SYMBOL -> true
        else -> false
    }
}

data class ConsentResult(val cer: Float, val passed: Boolean)

object ConsentMatcher {
    const val MAX_CER = 0.25f

    /**
     * CER of [sentence] against the best-matching window of [transcript] that starts within the
     * first half-sentence of the transcript (semi-global edit distance; the consent sentence must
     * be read first, anything after it is free).
     */
    fun match(sentence: String, transcript: String): ConsentResult {
        val s = ConsentText.normalize(sentence).codePoints().toArray()
        val t = ConsentText.normalize(transcript).codePoints().toArray()
        require(s.isNotEmpty()) { "empty consent sentence" }
        val maxStart = s.size / 2
        var prev = IntArray(t.size + 1) { j -> if (j <= maxStart) 0 else j - maxStart }
        var cur = IntArray(t.size + 1)
        for (i in 1..s.size) {
            cur[0] = i
            for (j in 1..t.size) {
                val sub = prev[j - 1] + if (s[i - 1] == t[j - 1]) 0 else 1
                cur[j] = minOf(sub, prev[j] + 1, cur[j - 1] + 1)
            }
            val tmp = prev; prev = cur; cur = tmp
        }
        val cer = (prev.min().toFloat() / s.size).coerceAtMost(1f)
        return ConsentResult(cer, cer < MAX_CER)
    }
}

object SpeakerCheck {
    const val MIN_SIM = 0.5f

    fun cosine(a: FloatArray, b: FloatArray): Float {
        require(a.size == b.size) { "embedding sizes differ: ${a.size} vs ${b.size}" }
        var ab = 0.0
        var aa = 0.0
        var bb = 0.0
        for (i in a.indices) {
            ab += a[i].toDouble() * b[i]; aa += a[i].toDouble() * a[i]; bb += b[i].toDouble() * b[i]
        }
        return if (aa == 0.0 || bb == 0.0) 0f else (ab / sqrt(aa * bb)).toFloat()
    }
}
