package com.voicetwin.text

import com.voicetwin.engine.api.Lang
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TextPlannerTest {
    private val p = TextPlanner()

    @Test fun pureHindi() = assertEquals(listOf(Utterance(Lang.HI, "आज मौसम अच्छा है।", 1)), p.plan("आज मौसम अच्छा है।"))

    @Test fun pureEnglish() = assertEquals(listOf(Utterance(Lang.EN, "Good morning.", 1)), p.plan("Good morning."))

    @Test fun alternating_threeUtterances() {
        val plan = p.plan("नमस्ते। How are you? मैं ठीक हूँ।")
        assertEquals(listOf(Lang.HI, Lang.EN, Lang.HI), plan.map { it.lang })
    }

    @Test fun sameLanguageNeighbours_merged() {
        val plan = p.plan("Hello. How are you? नमस्ते।")
        assertEquals(2, plan.size)
        assertEquals(Utterance(Lang.EN, "Hello. How are you?", 2), plan[0])
    }

    @Test fun hinglish_becomesHindi() {
        val plan = p.plan("kya haal hai bro?")
        assertEquals(Lang.HI, plan.single().lang)
        assertEquals("क्या हाल है bro?", plan.single().text)
    }

    @Test fun hindiCurrency_normalised() =
        assertEquals("पाँच सौ रुपये दीजिए", p.plan("₹500 दीजिए").single().text)

    @Test fun englishTime_normalised() =
        assertEquals("Meeting at seven thirty.", p.plan("Meeting at 7:30.").single().text)

    @Test fun symbolsOnly_noUtterance() {
        assertTrue(p.plan("!!! 🙂").isEmpty())
        assertTrue(p.plan("   ").isEmpty())
    }

    @Test fun hindiWithEnglishWord_staysHindiLatinIntact() =
        assertEquals(listOf(Utterance(Lang.HI, "मेरा phone नंबर बदल गया।", 1)), p.plan("मेरा phone नंबर बदल गया।"))

    @Test fun numbersOnly_followTheText() {
        assertEquals(Lang.HI, p.plan("मेरा नंबर है। 42।").last().lang)
        assertEquals(Lang.EN, p.plan("My number is. 42.").last().lang)
    }

    @Test fun numbersOnlyText_defaultsToEnglish() =
        assertEquals(listOf(Utterance(Lang.EN, "forty two", 1)), p.plan("42"))

    @Test fun englishSentenceWithToMe_staysEnglish() =
        assertEquals(Lang.EN, p.plan("Give it to me please.").single().lang)

    @Test fun longParagraph_countsChunks() {
        val text = (1..60).joinToString(" ") { "word" }
        assertEquals(3, p.plan(text).single().sentences)
    }
}
