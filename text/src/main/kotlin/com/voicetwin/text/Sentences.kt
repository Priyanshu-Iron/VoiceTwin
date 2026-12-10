package com.voicetwin.text

/**
 * Basic sentence splitter (P3): splits after runs of `। ॥ ? ! . …` and at newlines, keeping the
 * end punctuation. Abbreviations and decimals are handled by the P4 text pipeline.
 */
object Sentences {
    private const val TERMINATORS = "।॥?!.…"

    fun split(text: String): List<String> {
        val out = mutableListOf<String>()
        for (line in text.split('\n', '\r')) {
            val sb = StringBuilder()
            for ((i, ch) in line.withIndex()) {
                sb.append(ch)
                val next = line.getOrNull(i + 1)
                if (ch in TERMINATORS && (next == null || next !in TERMINATORS)) {
                    sb.flushTo(out)
                }
            }
            sb.flushTo(out)
        }
        return out
    }

    private fun StringBuilder.flushTo(out: MutableList<String>) {
        val s = toString().trim()
        if (s.isNotEmpty()) out += s
        setLength(0)
    }
}
