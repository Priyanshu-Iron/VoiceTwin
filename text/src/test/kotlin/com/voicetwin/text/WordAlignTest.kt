package com.voicetwin.text

import org.junit.Assert.assertEquals
import org.junit.Test

class WordAlignTest {
    @Test
    fun hindi_findsWindowDespiteAsrErrors() {
        assertEquals(
            "सहमति है कि इस ऐप",
            WordAlign.window("मेरी सहमति है कि इस ऐप में मेरी आवाज़", "सहमति है कि इस एप"),
        )
    }

    @Test
    fun english_exactWindow() {
        assertEquals("there my", WordAlign.window("Hello there my friend", "there my"))
    }

    @Test
    fun keepsOriginalPunctuationAndCase() {
        assertEquals("Hello, there", WordAlign.window("Hello, there my friend.", "hello there"))
    }

    @Test
    fun prefixWindow() {
        assertEquals("मेरी सहमति", WordAlign.window("मेरी सहमति है", "मेरी सहमती"))
    }

    @Test
    fun blankQuery_returnsWholeReference() {
        assertEquals("a b c", WordAlign.window("a b c", "  "))
    }
}
