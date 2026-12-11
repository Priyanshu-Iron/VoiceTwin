package com.voicetwin.speak

import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Test

class OutputNamesTest {
    @Test
    fun fileName_hasTimestamp_andAiLabel() {
        assertEquals(
            "VoiceTwin_20261210_073005_AI-generated.wav",
            OutputNames.fileName(LocalDateTime.of(2026, 12, 10, 7, 30, 5)),
        )
    }

    @Test
    fun comment_isFixed() = assertEquals("AI-generated voice (VoiceTwin)", OutputNames.COMMENT)
}
