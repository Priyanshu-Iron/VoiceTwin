package com.voicetwin.engine.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ApiTypesTest {
    @Test
    fun synthParams_rejectsStepsOutsideRange() {
        assertThrows(IllegalArgumentException::class.java) { SynthParams(numSteps = 3) }
        assertThrows(IllegalArgumentException::class.java) { SynthParams(numSteps = 33) }
        assertEquals(4, SynthParams(4).numSteps)
        assertEquals(32, SynthParams(32).numSteps)
    }
}
