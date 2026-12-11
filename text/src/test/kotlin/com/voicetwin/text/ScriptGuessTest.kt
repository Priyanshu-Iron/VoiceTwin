package com.voicetwin.text

import org.junit.Assert.assertEquals
import org.junit.Test

class ScriptGuessTest {
    @Test
    fun devanagari() = assertEquals(Script.DEVANAGARI, ScriptGuess.of("नमस्ते"))

    @Test
    fun latin() = assertEquals(Script.LATIN, ScriptGuess.of("hello"))

    @Test
    fun noLetters_isNone() = assertEquals(Script.NONE, ScriptGuess.of("🙂 123 !!"))

    @Test
    fun mixed_majorityWins() = assertEquals(Script.DEVANAGARI, ScriptGuess.of("मेरा phone नंबर"))

    @Test
    fun mixed_latinMajority() = assertEquals(Script.LATIN, ScriptGuess.of("my phone नंबर"))
}
