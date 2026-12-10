package com.voicetwin.text

import org.junit.Assert.assertEquals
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
    fun abbreviation_splitsForNow_p4FixesIt() {
        assertEquals(2, Sentences.split("Mr. Rao").size)
    }

    @Test
    fun doubleDanda_splits() {
        assertEquals(listOf("एक॥", "दो"), Sentences.split("एक॥ दो"))
    }
}
