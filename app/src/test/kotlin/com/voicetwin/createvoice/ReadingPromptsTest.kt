package com.voicetwin.createvoice

import com.voicetwin.engine.api.Lang
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadingPromptsTest {
    @Test
    fun hindiPrompts_areDevanagariOnly_englishPrompts_latinOnly() {
        assertTrue(ReadingPrompts.HI.size >= 8 && ReadingPrompts.EN.size >= 8)
        ReadingPrompts.HI.forEach { assertTrue(it, it.none { c -> c in 'a'..'z' || c in 'A'..'Z' }) }
        ReadingPrompts.EN.forEach { assertTrue(it, it.none { c -> c in 'ऀ'..'ॿ' }) }
    }

    @Test
    fun pick_givesDistinctPromptsOfTheLanguage_avoidingExcluded() {
        val first = ReadingPrompts.pick(Lang.HI, Random(1))
        assertEquals(2, first.size)
        assertEquals(2, first.distinct().size)
        assertTrue(ReadingPrompts.HI.containsAll(first))
        val next = ReadingPrompts.pick(Lang.HI, Random(1), exclude = first.toSet())
        assertTrue(next.none { it in first })
        assertTrue(ReadingPrompts.EN.containsAll(ReadingPrompts.pick(Lang.EN, Random(2))))
    }
}
