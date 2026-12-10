package com.voicetwin.text

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HinglishTest {
    @Test fun greeting() = assertTrue(Hinglish.isHinglish("kya haal hai"))
    @Test fun withAmbiguousWords() = assertTrue(Hinglish.isHinglish("main ghar ja raha hoon"))
    @Test fun question() = assertTrue(Hinglish.isHinglish("aap kaise ho?"))
    @Test fun suffixHeuristic() = assertTrue(Hinglish.isHinglish("hum kal milenge aur khelenge"))
    @Test fun withEnglishLoanwords() = assertTrue(Hinglish.isHinglish("bro mera phone kahan hai"))

    @Test fun englishSentence_notHinglish() {
        listOf(
            "I want to go to the market today.",
            "Is this the right way to the station?",
            "The meeting is at the main office.",
            "Give me a call when you are free.",
            "Do not forget to bring the documents.",
            "She said the movie was very good.",
            "We will be there by nine in the morning.",
            "Please send me the report by email.",
            "My brother lives in Pune with his family.",
            "Can you help me with this problem?",
        ).forEach { assertFalse(it, Hinglish.isHinglish(it)) }
    }

    @Test fun singleHindiWord_isMinority() = assertFalse(Hinglish.isHinglish("I love chai"))
    @Test fun empty() = assertFalse(Hinglish.isHinglish(""))

    @Test fun convert_keepsEnglishLoanwords() =
        assertEquals("क्या हाल है bro", Hinglish.toDevanagari("kya haal hai bro", ItransTransliterator.default()))

    @Test fun convert_keepsPunctuation() =
        assertEquals("आप कैसे हो?", Hinglish.toDevanagari("aap kaise ho?", ItransTransliterator.default()))

    @Test fun convert_lexiconSpellings() =
        assertEquals("मैं घर जा रहा हूँ", Hinglish.toDevanagari("main ghar ja raha hoon", ItransTransliterator.default()))
}
