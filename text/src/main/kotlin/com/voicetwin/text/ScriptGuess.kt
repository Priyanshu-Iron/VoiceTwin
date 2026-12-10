package com.voicetwin.text

enum class Script { DEVANAGARI, LATIN, NONE }

/** Which script most of the letters in a text are written in (decides the engine in P3). */
object ScriptGuess {
    fun of(text: String): Script {
        var dev = 0
        var lat = 0
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            when {
                cp in 0x0900..0x097F && (Character.isLetter(cp) || Character.getType(cp).isMark()) -> dev++
                Character.isLetter(cp) && Character.UnicodeScript.of(cp) == Character.UnicodeScript.LATIN -> lat++
            }
            i += Character.charCount(cp)
        }
        return when {
            dev == 0 && lat == 0 -> Script.NONE
            dev >= lat -> Script.DEVANAGARI
            else -> Script.LATIN
        }
    }

    private fun Int.isMark() = this == Character.NON_SPACING_MARK.toInt() || this == Character.COMBINING_SPACING_MARK.toInt()
}
