package com.voicetwin.bench

import com.voicetwin.engine.api.Lang
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BenchReportTest {
    private val device = linkedMapOf("model" to "Pixel, \"emu\"", "abi" to "x86_64")
    private val rows = listOf(
        BenchResult(BenchCase("zipvoice-en", Lang.EN, 4, "t"), "ok", coldLoadMs = 812, firstAudioMs = 900, totalMs = 1500, audioSec = 2.5, rtf = 0.6, peakRssMb = 410.5, rssReset = true, similarity = 0.71),
        BenchResult(BenchCase("indicf5-hi", Lang.HI, 16, "t"), "skipped", note = "missing packs: indicf5-hi"),
    )

    @Test
    fun csv_hasHeaderAndOneRowPerResult_andDeviceComment() {
        val lines = BenchReport.csv(device, rows).trimEnd().lines()
        assertEquals("# model=\"Pixel, \"\"emu\"\"\"", lines[0])
        assertEquals("# abi=x86_64", lines[1])
        assertEquals(BenchReport.HEADER, lines[2])
        assertEquals("zipvoice-en,EN,4,ok,,812,900,1500,2.500,0.600,410.5,true,0.710", lines[3])
        assertEquals("indicf5-hi,HI,16,skipped,missing packs: indicf5-hi,0,0,0,0.000,0.000,0.0,false,", lines[4])
        assertEquals(5, lines.size)
    }

    @Test
    fun json_roundTrips() {
        val json = BenchReport.json(device, rows)
        val back = BenchReport.parse(json)
        assertEquals(device, back.device)
        assertEquals(rows.map { it.case.engineId to it.status }, back.rows.map { it.engineId to it.status })
        assertEquals(0.6, back.rows[0].rtf, 1e-9)
        assertTrue(back.rows[1].similarity == null)
    }
}
