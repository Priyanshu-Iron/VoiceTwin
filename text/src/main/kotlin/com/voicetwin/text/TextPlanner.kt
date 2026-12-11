package com.voicetwin.text

import com.voicetwin.engine.api.Lang

/** A run of consecutive sentences for one engine; [text] is already normalised. */
data class Utterance(val lang: Lang, val text: String, val sentences: Int)

/**
 * Raw text → what to speak, in which language (design §6 routing, §9 text):
 * split into sentences → Hinglish to Devanagari → language by majority script (sentences with no
 * letters follow their neighbours) → normalise numbers/symbols → drop empty → merge neighbours.
 * English words inside a Hindi sentence stay Latin; DhVaani's vocabulary covers them.
 */
class TextPlanner(private val translit: Transliterator = ItransTransliterator.default()) {
    fun plan(text: String): List<Utterance> {
        val overall = ScriptGuess.of(text)
        val out = mutableListOf<Utterance>()
        for (raw in Sentences.split(text)) {
            var s = raw
            var script = ScriptGuess.of(s)
            if (script == Script.LATIN && Hinglish.isHinglish(s)) {
                s = Hinglish.toDevanagari(s, translit)
                script = Script.DEVANAGARI
            }
            val lang = when (script) {
                Script.DEVANAGARI -> Lang.HI
                Script.LATIN -> Lang.EN
                Script.NONE -> out.lastOrNull()?.lang ?: if (overall == Script.DEVANAGARI) Lang.HI else Lang.EN
            }
            val norm = (if (lang == Lang.HI) HindiNormalizer else EnglishNormalizer).normalize(s)
            if (ScriptGuess.of(norm) == Script.NONE) continue
            val last = out.lastOrNull()
            if (last != null && last.lang == lang) {
                out[out.lastIndex] = last.copy(text = "${last.text} $norm", sentences = last.sentences + 1)
            } else {
                out += Utterance(lang, norm, 1)
            }
        }
        return out
    }
}
