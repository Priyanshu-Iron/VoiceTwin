package com.voicetwin.text

/**
 * Sentence splitter: splits after runs of `। ॥ ? ! . …` followed by whitespace (or the end) and
 * at newlines, keeping the end punctuation. A dot does not end a sentence after a known
 * abbreviation or a single-letter initial, or inside a number or domain (no whitespace follows).
 * Sentences longer than [maxWords] words are cut at commas, else every [maxWords] words, so one
 * generation never runs for minutes.
 */
object Sentences {
    private const val TERMINATORS = "।॥?!.…"
    private val ABBREVIATIONS = setOf("mr", "mrs", "ms", "dr", "st", "vs", "etc", "eg", "ie", "prof", "sr", "jr", "no", "डॉ", "श्री", "श्रीमती")

    fun split(text: String, maxWords: Int = 25): List<String> =
        text.split('\n', '\r').flatMap(::splitLine).flatMap { chunk(it, maxWords) }

    private fun splitLine(line: String): List<String> {
        val out = mutableListOf<String>()
        val sb = StringBuilder()
        for ((i, ch) in line.withIndex()) {
            sb.append(ch)
            val next = line.getOrNull(i + 1)
            if (ch !in TERMINATORS || (next != null && next in TERMINATORS)) continue
            if (next != null && !next.isWhitespace() && next != '"' && next != '\'' && next != ')') continue
            if (ch == '.' && isAbbreviationOrInitial(sb)) continue
            sb.flushTo(out)
        }
        sb.flushTo(out)
        return out
    }

    /** The word before the final dot: a known abbreviation ("Dr", "e.g") or one letter ("A"). */
    private fun isAbbreviationOrInitial(sb: StringBuilder): Boolean {
        val body = sb.substring(0, sb.length - 1)
        val word = body.takeLastWhile { !it.isWhitespace() }
        val bare = word.replace(".", "").lowercase()
        if (bare.isEmpty()) return false
        if (bare in ABBREVIATIONS) return true
        return bare.length == 1 && bare[0].isLetter()
    }

    private fun chunk(sentence: String, maxWords: Int): List<String> {
        val words = sentence.split(' ').filter { it.isNotEmpty() }
        if (words.size <= maxWords) return listOf(sentence)
        val out = mutableListOf<String>()
        var cur = mutableListOf<String>()
        for ((i, w) in words.withIndex()) {
            cur += w
            val atComma = w.endsWith(',') || w.endsWith('،')
            val remaining = words.size - i - 1
            if (cur.size >= maxWords || (atComma && cur.size >= maxWords / 3 && remaining > 0)) {
                out += cur.joinToString(" ")
                cur = mutableListOf()
            }
        }
        if (cur.isNotEmpty()) out += cur.joinToString(" ")
        return out
    }

    private fun StringBuilder.flushTo(out: MutableList<String>) {
        val s = toString().trim()
        if (s.isNotEmpty()) out += s
        setLength(0)
    }
}
