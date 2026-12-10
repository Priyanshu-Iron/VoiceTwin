package com.voicetwin.safety

import com.voicetwin.engine.api.Lang
import kotlin.random.Random

/** The consent sentences a speaker must read at the start of each take (design §8.3). */
class ConsentPool(val hi: List<String>, val en: List<String>) {
    fun pick(lang: Lang, random: Random, exclude: Set<String> = emptySet()): String {
        val all = if (lang == Lang.HI) hi else en
        val candidates = (all - exclude).ifEmpty { all }
        return candidates[random.nextInt(candidates.size)]
    }

    companion object {
        fun load(): ConsentPool = ConsentPool(lines("/consent_hi.txt"), lines("/consent_en.txt"))

        private fun lines(name: String): List<String> =
            checkNotNull(ConsentPool::class.java.getResourceAsStream(name)) { "$name missing" }
                .bufferedReader(Charsets.UTF_8).use { r -> r.readLines().map { it.trim() }.filter { it.isNotEmpty() } }
    }
}
