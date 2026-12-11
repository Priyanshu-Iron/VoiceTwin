package com.voicetwin.createvoice

import org.junit.Assert.assertEquals
import org.junit.Test

class ScriptTextTest {
    private val consent = "I agree that this app may copy my voice, and the morning train left early."
    private val prompts = listOf("I usually take a short walk after dinner.", "The library was quiet this morning.")
    private val script = (listOf(consent) + prompts).joinToString(" ")

    @Test
    fun readTheScript_withRecogniserSlips_usesTheScript() {
        val heard = "i agree that this app may copy my voice and the morning train left early " +
            "i usually take a short wok after diner the library was quite this morning"
        assertEquals(script, ScriptText.choose(script, heard))
    }

    @Test
    fun hindiScript_withRecogniserSlips_usesTheScript() {
        val s = "मेरी सहमति है कि इस ऐप में मेरी आवाज़ की नकल बने। आज सुबह मैंने गरम चाय के साथ नाश्ता किया।"
        val heard = "मेरी सहमती है कि इस एप में मेरी आवाज की नक्ल बने आज सुबह मैने गरम चाय के साथ नाश्ता किया"
        assertEquals(s, ScriptText.choose(s, heard))
    }

    @Test
    fun skippedASentence_keepsWhatWasHeard() {
        val heard = "i agree that this app may copy my voice and the morning train left early i usually take a short walk after dinner"
        assertEquals(heard, ScriptText.choose(script, heard))
    }

    @Test
    fun talkedAboutSomethingElse_keepsWhatWasHeard() {
        val heard = "i agree that this app may copy my voice and the morning train left early and then we went to the market to buy vegetables for the week"
        assertEquals(heard, ScriptText.choose(consent, heard))
    }
}
