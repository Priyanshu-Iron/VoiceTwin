package com.voicetwin.engine.zipvoice

import java.io.File

/**
 * Makes sherpa-onnx say English-engine words its lexicon lacks, which it otherwise skips without a
 * word ("Priyanshu is my papa" came out as "is my papa"). An unknown word is spelled out by
 * [RomanG2p] and written as a hyphen-joined chain of pseudo-words, one per sound; sherpa-onnx looks
 * up each part of a hyphenated word it does not know, and [lexicon] gives every part its sound.
 * The engine loads that small lexicon once, so new words need no reload.
 */
internal class UnknownWords(private val known: Set<String>) {
    /** [text] with every word the lexicon lacks replaced by its sound chain; the rest unchanged. */
    fun rewrite(text: String): String = WORD.replace(text) { m ->
        val word = m.value
        if (isKnown(word)) word else spell(word) ?: word
    }

    private fun isKnown(word: String): Boolean {
        if (word.lowercase() in known) return true
        val parts = word.split('-').filter { it.isNotEmpty() }
        return parts.size > 1 && parts.all { it.lowercase() in known }
    }

    private fun spell(word: String): String? =
        RomanG2p.sounds(word).takeIf { it.isNotEmpty() }?.joinToString("-") { key(it) }

    companion object {
        private val WORD = Regex("[A-Za-z][A-Za-z'\\-]*")

        /** The pseudo-word for one sound: lowercase letters that no lexicon uses. */
        fun key(sound: String): String {
            val i = RomanG2p.ALL.indexOf(sound)
            require(i >= 0) { "no key for this sound" }
            return "qzx" + ('a' + i / 26) + ('a' + i % 26)
        }

        /** The lexicon of pseudo-words, in sherpa-onnx's `word || sounds` format. */
        fun lexicon(): String = RomanG2p.ALL.joinToString("\n", postfix = "\n") { "${key(it)} || $it" }

        /** The words in sherpa-onnx lexicon [files] (`word || sounds` or `word sounds`), lowercased. */
        fun load(files: List<File>): UnknownWords {
            val known = HashSet<String>(1 shl 18)
            for (f in files) f.forEachLine(Charsets.UTF_8) { line ->
                val k = (if ("||" in line) line.substringBefore("||") else line.substringBefore(' ')).trim()
                if (k.isNotEmpty() && k.all { it.code < 128 }) known += k.lowercase()
            }
            return UnknownWords(known)
        }
    }
}
