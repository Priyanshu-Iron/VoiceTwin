package com.voicetwin.text

/** The bundled romanised-Hindi lexicon (`hinglish_lexicon.txt`) and English keep-list. */
object HinglishLexicon {
    /** Romanised Hindi words that count as evidence of Hinglish. */
    val hindi: Set<String>
    /** Hindi words that are also common English words ("to", "me", "main"): not evidence. */
    val ambiguous: Set<String>
    /** Spelling overrides for the transliterator. */
    val spellings: Map<String, String>
    /** English loanwords kept in Latin inside a Hinglish sentence. */
    val keepEnglish: Set<String>

    init {
        val hindi = mutableSetOf<String>()
        val ambiguous = mutableSetOf<String>()
        val spellings = mutableMapOf<String, String>()
        resource("/hinglish_lexicon.txt").forEach { line ->
            val f = line.split('\t')
            val w = f[0].trim().lowercase()
            if (w.isEmpty()) return@forEach
            if (f.getOrNull(2)?.trim() == "!") ambiguous += w else hindi += w
            f.getOrNull(1)?.trim()?.takeIf { it.isNotEmpty() }?.let { spellings[w] = it }
        }
        this.hindi = hindi
        this.ambiguous = ambiguous
        this.spellings = spellings
        keepEnglish = resource("/hinglish_english_keep.txt").map { it.trim().lowercase() }.filter { it.isNotEmpty() }.toSet()
    }

    private fun resource(name: String): List<String> =
        checkNotNull(HinglishLexicon::class.java.getResourceAsStream(name)) { "missing $name" }
            .bufferedReader(Charsets.UTF_8).readLines().filter { !it.startsWith("#") }
}

/** Detects Roman-script Hindi ("kya haal hai") and converts it to Devanagari for the Hindi engine. */
object Hinglish {
    private val WORD = Regex("[A-Za-z]+")
    private val SUFFIXES = listOf("iye", "enge", "engi", "unga", "ungi", "oge", "ogi", "wala", "wali", "wale")

    private fun isHindiWord(w: String): Boolean {
        val l = w.lowercase()
        if (l in HinglishLexicon.ambiguous || l in HinglishLexicon.keepEnglish) return false
        return l in HinglishLexicon.hindi || (l.length > 4 && SUFFIXES.any { l.endsWith(it) })
    }

    /** At least two Hindi words making up at least half of the non-ambiguous words. */
    fun isHinglish(sentence: String): Boolean {
        val words = WORD.findAll(sentence).map { it.value }.toList()
        if (words.isEmpty()) return false
        val counted = words.filter { it.lowercase() !in HinglishLexicon.ambiguous }
        val hindi = counted.count(::isHindiWord)
        return hindi >= 2 && hindi * 2 >= counted.size
    }

    /** Transliterates every Latin word except English loanwords on the keep-list. */
    fun toDevanagari(sentence: String, t: Transliterator): String =
        WORD.replace(sentence) { m ->
            if (m.value.lowercase() in HinglishLexicon.keepEnglish) m.value else t.toDevanagari(m.value)
        }
}
