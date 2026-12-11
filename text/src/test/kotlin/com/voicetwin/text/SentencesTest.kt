package com.voicetwin.text

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SentencesTest {
    @Test
    fun hindi_splitsOnDandaAndMarks() {
        val s = Sentences.split("नमस्ते। आप कैसे हैं? ठीक!")
        assertEquals(listOf("नमस्ते।", "आप कैसे हैं?", "ठीक!"), s)
    }

    @Test
    fun english_splitsOnPunctuationAndNewlines() {
        assertEquals(listOf("Hi.", "How are you?", "Fine"), Sentences.split("Hi. How are you?\nFine"))
    }

    @Test
    fun blank_isEmpty() {
        assertEquals(emptyList<String>(), Sentences.split("  \n "))
    }

    @Test
    fun noEndPunctuation_isOneSentence() {
        assertEquals(listOf("No end"), Sentences.split("No end"))
    }

    @Test
    fun repeatedMarks_stayTogether() {
        assertEquals(listOf("What?!", "Yes…"), Sentences.split("What?! Yes…"))
    }

    @Test
    fun abbreviation_doesNotSplit() {
        assertEquals(listOf("Dr. Rao is here.", "Hi."), Sentences.split("Dr. Rao is here. Hi."))
        assertEquals(1, Sentences.split("Mr. Rao").size)
    }

    @Test
    fun hindiAbbreviation_doesNotSplit() {
        assertEquals(listOf("डॉ. शर्मा आए।"), Sentences.split("डॉ. शर्मा आए।"))
    }

    @Test
    fun decimal_doesNotSplit() {
        assertEquals(listOf("Pi is 3.14 today."), Sentences.split("Pi is 3.14 today."))
    }

    @Test
    fun initials_doNotSplit() {
        assertEquals(1, Sentences.split("A. P. J. Abdul Kalam was great.").size)
    }

    @Test
    fun domain_doesNotSplit() {
        assertEquals(listOf("visit example.com now.", "ok"), Sentences.split("visit example.com now. ok"))
    }

    @Test
    fun longRun_isChunked() {
        val words = (1..60).joinToString(" ") { "w$it" }
        val chunks = Sentences.split(words)
        assertEquals(3, chunks.size)
        assertTrue(chunks.all { it.split(" ").size <= 25 })
        assertEquals(words, chunks.joinToString(" "))
    }

    @Test
    fun longRun_prefersCommas() {
        val a = (1..20).joinToString(" ") { "a$it" }
        val b = (1..20).joinToString(" ") { "b$it" }
        val chunks = Sentences.split("$a, $b")
        assertEquals(listOf("$a,", b), chunks)
    }

    @Test
    fun doubleDanda_splits() {
        assertEquals(listOf("एक॥", "दो"), Sentences.split("एक॥ दो"))
    }
}
