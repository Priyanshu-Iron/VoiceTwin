package com.voicetwin.bench

import org.junit.Assert.assertEquals
import org.junit.Test

class ProcMemoryTest {
    @Test
    fun peakKb_parsesVmHwm() =
        assertEquals(412_345L, ProcMemory.peakKb("Name:\tvoicetwin\nVmPeak:\t 9999 kB\nVmHWM:\t  412345 kB\nVmRSS:\t 1 kB\n"))

    @Test
    fun peakKb_missingLine_is0() = assertEquals(0L, ProcMemory.peakKb("Name:\tx\n"))
}
