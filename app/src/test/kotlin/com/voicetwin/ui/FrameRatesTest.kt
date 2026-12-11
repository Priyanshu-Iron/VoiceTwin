package com.voicetwin.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class FrameRatesTest {
    private val moto = listOf(60.000004f, 120.00001f, 90f)

    @Test fun picksTheTopRate_onA120HzPanel() = assertEquals(120.00001f, FrameRates.pick(moto, 0), 0f)

    @Test fun stillAsks_whenLightlyWarm() = assertEquals(120.00001f, FrameRates.pick(moto, 1), 0f)

    @Test fun letsTheSystemChoose_whenWarm() {
        assertEquals(0f, FrameRates.pick(moto, 2), 0f) // moderate
        assertEquals(0f, FrameRates.pick(moto, 4), 0f) // critical
    }

    @Test fun asksNothing_onA60HzPanel() = assertEquals(0f, FrameRates.pick(listOf(60.000004f), 0), 0f)

    @Test fun asksNothing_withoutModes() = assertEquals(0f, FrameRates.pick(emptyList(), 0), 0f)

    @Test fun picks90_onA90HzPanel() = assertEquals(90f, FrameRates.pick(listOf(60f, 90f), 0), 0f)
}
