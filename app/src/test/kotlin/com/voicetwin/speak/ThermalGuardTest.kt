package com.voicetwin.speak

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ThermalGuardTest {
    @Test
    fun cool_goesStraightOn() = runTest {
        ThermalGuard({ ThermalGuard.NONE }).beforeNextSentence()
        assertEquals(0L, currentTime)
    }

    @Test
    fun warm_restsBetweenSentences() = runTest {
        ThermalGuard({ ThermalGuard.MODERATE }, restMs = 3000).beforeNextSentence()
        assertEquals(3000L, currentTime)
    }

    @Test
    fun hot_stops() = runTest {
        assertThrows(TooHotException::class.java) {
            kotlinx.coroutines.runBlocking { ThermalGuard({ ThermalGuard.SEVERE }).beforeNextSentence() }
        }
    }
}
