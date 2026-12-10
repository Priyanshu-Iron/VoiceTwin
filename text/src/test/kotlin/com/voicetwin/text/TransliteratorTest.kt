package com.voicetwin.text

import org.junit.Assert.assertEquals
import org.junit.Test

class TransliteratorTest {
    private val rules = ItransTransliterator()
    private val full = ItransTransliterator.default()

    @Test fun namaste() = assertEquals("नमस्ते", rules.toDevanagari("namaste"))
    @Test fun kaise() = assertEquals("कैसे", rules.toDevanagari("kaise"))
    @Test fun aap() = assertEquals("आप", rules.toDevanagari("aap"))
    @Test fun hai() = assertEquals("है", rules.toDevanagari("hai"))
    @Test fun bahut() = assertEquals("बहुत", rules.toDevanagari("bahut"))
    @Test fun pyaar() = assertEquals("प्यार", rules.toDevanagari("pyaar"))
    @Test fun ghar() = assertEquals("घर", rules.toDevanagari("ghar"))
    @Test fun shukriya() = assertEquals("शुक्रिया", rules.toDevanagari("shukriya"))
    @Test fun kal() = assertEquals("कल", rules.toDevanagari("kal"))
    @Test fun dhanyavaad() = assertEquals("धन्यवाद", rules.toDevanagari("dhanyavaad"))
    @Test fun finalA_isLong() = assertEquals("क्या", rules.toDevanagari("kya"))
    @Test fun finalI_isLong() = assertEquals("भी", rules.toDevanagari("bhi"))
    @Test fun anusvaraBeforeStop() = assertEquals("हिंदी", rules.toDevanagari("hindi"))
    @Test fun noAnusvaraBeforeSemivowel() = assertEquals("सन्यम", rules.toDevanagari("sanyam"))
    @Test fun doubleConsonantCluster() = assertEquals("अच्छा", rules.toDevanagari("accha"))
    @Test fun capitalised() = assertEquals("कैसे", rules.toDevanagari("Kaise"))
    @Test fun lexicon_nahi() = assertEquals("नहीं", full.toDevanagari("nahi"))
    @Test fun lexicon_main() = assertEquals("मैं", full.toDevanagari("main"))
    @Test fun lexicon_hoon() = assertEquals("हूँ", full.toDevanagari("hoon"))
    @Test fun nonLatin_unchanged() = assertEquals("123", rules.toDevanagari("123"))
}
