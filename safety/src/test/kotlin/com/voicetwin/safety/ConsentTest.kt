package com.voicetwin.safety

import com.voicetwin.engine.api.Lang
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ConsentPoolTest {
    private val pool = ConsentPool.load()

    @Test
    fun pools_have50Each_unique() {
        assertEquals(50, pool.hi.size)
        assertEquals(50, pool.en.size)
        assertEquals(50, pool.hi.toSet().size)
        assertEquals(50, pool.en.toSet().size)
    }

    @Test
    fun english_containsRequiredPhrases_wordCount() {
        for (s in pool.en) {
            assertTrue(s, "my voice" in s.lowercase() && "this app" in s.lowercase())
            assertTrue(s, s.split(" ").size in 10..20)
            assertFalse(s, s.any { it.isDigit() })
        }
    }

    @Test
    fun hindi_devanagariOnly_containsRequiredPhrases_noGenderedVerb() {
        for (s in pool.hi) {
            assertTrue(s, "मेरी आवाज़" in s && "इस ऐप" in s && "मेरी सहमति" in s)
            assertTrue(s, s.split(" ").size in 10..20)
            assertFalse(s, Regex("देता|देती").containsMatchIn(s))
            assertTrue(s, s.all { it in 'ऀ'..'ॿ' || it == ' ' || it == ',' })
        }
    }

    @Test
    fun pick_respectsExclude() {
        val all = pool.hi.toSet() - pool.hi.first()
        assertEquals(pool.hi.first(), pool.pick(Lang.HI, Random(1), exclude = all))
    }

    @Test
    fun pick_isDeterministicForSeed() {
        assertEquals(pool.pick(Lang.EN, Random(42)), pool.pick(Lang.EN, Random(42)))
        assertTrue(pool.pick(Lang.EN, Random(42)) in pool.en)
    }
}

class ConsentMatcherTest {
    private val s = "I agree that this app may copy my voice, and the morning train left the station early."

    @Test fun identical_cer0() = assertEquals(0f, ConsentMatcher.match(s, s).cer, 0f)

    @Test fun sentenceThenMore_cer0() =
        assertEquals(0f, ConsentMatcher.match(s, "$s Today I went to the market and bought some apples.").cer, 0f)

    @Test fun fillerPrefix_cer0() = assertEquals(0f, ConsentMatcher.match(s, "uh $s").cer, 0f)

    @Test
    fun oneSubstitution_in20chars_is005() {
        val r = ConsentMatcher.match("abcdefghij klmnopqrs", "abcdefghij klmnopqrz")
        assertEquals(0.05f, r.cer, 1e-6f)
        assertTrue(r.passed)
    }

    @Test fun punctuationAndCase_ignored() =
        assertEquals(0f, ConsentMatcher.match(s, s.uppercase().replace(",", "").replace(".", "!")).cer, 0f)

    @Test fun hindiNukta_folded() = assertEquals(0f, ConsentMatcher.match("ज़रूर", "जरूर").cer, 0f)

    @Test fun hindiDanda_ignored() =
        assertEquals(0f, ConsentMatcher.match("मेरी आवाज़ की नकल बने।", "मेरी आवाज की नकल बने").cer, 0f)

    @Test
    fun unrelated_fails() {
        val r = ConsentMatcher.match(s, "the weather is lovely and we should go for a long walk in the park today")
        assertTrue("${r.cer}", r.cer > 0.25f)
        assertFalse(r.passed)
    }

    @Test
    fun sentenceLateInTranscript_fails() {
        val other = "x".repeat(2 * ConsentText.normalize(s).length)
        assertFalse(ConsentMatcher.match(s, "$other $s").passed)
    }

    @Test
    fun emptyTranscript_cer1() {
        val r = ConsentMatcher.match(s, "")
        assertEquals(1f, r.cer, 0f)
        assertFalse(r.passed)
    }

    @Test
    fun normalize_foldsAndCollapses() {
        assertEquals("मेरी आवाज़".let { ConsentText.normalize(it) }, "मेरी आवाज")
        assertEquals("hello world", ConsentText.normalize("  Hello,   WORLD!! "))
        assertEquals(ConsentText.normalize("चाँद"), ConsentText.normalize("चांद"))
        assertNotEquals("", ConsentText.normalize("क़िला"))
    }
}

class SpeakerCheckTest {
    @Test
    fun cosine_identical1_orthogonal0() {
        assertEquals(1f, SpeakerCheck.cosine(floatArrayOf(1f, 2f, 3f), floatArrayOf(2f, 4f, 6f)), 1e-6f)
        assertEquals(0f, SpeakerCheck.cosine(floatArrayOf(1f, 0f), floatArrayOf(0f, 1f)), 1e-6f)
    }

    @Test
    fun cosine_zeroVector_is0() = assertEquals(0f, SpeakerCheck.cosine(floatArrayOf(0f, 0f), floatArrayOf(1f, 1f)), 0f)
}
