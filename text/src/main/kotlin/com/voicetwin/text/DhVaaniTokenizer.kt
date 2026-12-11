package com.voicetwin.text

import java.io.File
import java.text.Normalizer

/**
 * DhVaani-0.5 character tokenizer: one token per code point of the NFC text, as in the reference
 * runner (`tools/spike/dhvaani_ort.py: dhvaani_tokenize`). A full stop is appended when the text
 * does not end with sentence punctuation; characters outside the vocabulary are dropped.
 */
class DhVaaniTokenizer(private val vocab: Set<String>) {
    /** Number of code points dropped by the last [tokens] call (for diagnostics; never the text). */
    @Volatile var lastDropped: Int = 0
        private set

    fun tokens(text: String): Array<String> {
        val prepared = prepare(text)
        val out = ArrayList<String>(prepared.length + 1)
        var dropped = 0
        var i = 0
        while (i < prepared.length) {
            val cp = prepared.codePointAt(i)
            val s = String(Character.toChars(cp))
            if (s in vocab) out += s else dropped++
            i += Character.charCount(cp)
        }
        lastDropped = dropped
        return out.toTypedArray()
    }

    private fun prepare(text: String): String {
        val t = Normalizer.normalize(text, Normalizer.Form.NFC).trim()
        if (t.isEmpty()) return "."
        return if (t.last() in END_PUNCT) t else "$t."
    }

    companion object {
        private const val END_PUNCT = ";:,.!?；：，。！？"

        /** Reads `tokens.txt` (`<token>\t<id>` per line). */
        fun load(tokensTxt: File): DhVaaniTokenizer {
            val vocab = tokensTxt.readText(Charsets.UTF_8).split('\n')
                .filter { it.isNotEmpty() }
                .map { it.substringBeforeLast('\t') }
                .toSet()
            return DhVaaniTokenizer(vocab)
        }
    }
}
