package com.voicetwin.engine.zipvoice

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UnknownWordsTest {
    private fun sounds(word: String) = RomanG2p.sounds(word).joinToString("")

    @Test
    fun g2p_indianNamesAndHindiInLatinLetters() {
        assertEquals("pɹˈɪjənʃuː", sounds("Priyanshu"))
        assertEquals("nˈɑːm", sounds("naam"))
        assertEquals("mˈeɪɹɑː", sounds("mera"))
        assertEquals("ˈʌtʃɑː", sounds("accha"))
        assertEquals("kˈʌnɑː", sounds("khana"))
        assertEquals("bˈaɪ", sounds("bhai"))
        assertEquals("ʃˈɑː", sounds("Shah"))
        assertEquals("", sounds("123"))
    }

    @Test
    fun g2p_onlyReturnsSoundsThatHaveAKey() {
        for (w in listOf("Priyanshu", "Chhaya", "Jhansi", "Xavier", "Quazi", "Yamuna", "Ajay", "Gauri", "Rohit", "Deepika")) {
            assertTrue(w, RomanG2p.sounds(w).all { it in RomanG2p.ALL })
        }
    }

    @Test
    fun rewrite_knownWordsStay_unknownWordsBecomeSoundChains() {
        val words = UnknownWords(setOf("is", "my", "papa", "let's", "well-known"))
        val out = words.rewrite("Priyanshu is my Papa. Let's go, well-known!")
        val chain = RomanG2p.sounds("Priyanshu").joinToString("-") { UnknownWords.key(it) }
        assertEquals("$chain is my Papa. Let's ${RomanG2p.sounds("go").joinToString("-") { UnknownWords.key(it) }}, well-known!", out)
        assertTrue(chain.all { it in 'a'..'z' || it == '-' })
    }

    @Test
    fun lexicon_hasOneLinePerSound_inSherpaFormat_withDistinctKeys() {
        val lines = UnknownWords.lexicon().trimEnd().lines()
        assertEquals(RomanG2p.ALL.size, lines.size)
        assertEquals(lines.size, lines.map { it.substringBefore(" ||") }.toSet().size)
        assertTrue(lines.all { Regex("qzx[a-z]{2} \\|\\| \\S").matches(it) })
    }

    @Test
    fun load_readsBothLexiconFormats_asciiKeysLowercased() {
        val f = File.createTempFile("lex", ".txt").apply {
            writeText("Hello || h ə l oʊ\nworld w ɜː l d\n一 y0 i1\n\n", Charsets.UTF_8)
            deleteOnExit()
        }
        val out = UnknownWords.load(listOf(f)).rewrite("hello World")
        assertEquals("hello World", out)
    }
}
