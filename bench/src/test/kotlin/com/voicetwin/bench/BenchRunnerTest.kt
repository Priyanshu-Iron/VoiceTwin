package com.voicetwin.bench

import com.voicetwin.engine.api.Lang
import com.voicetwin.engine.api.ReferenceClip
import com.voicetwin.engine.api.SynthParams
import com.voicetwin.engine.api.VoiceCloneEngine
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BenchRunnerTest {
    private class Clock { var ns = 0L }

    /** Load costs 500 ms; each 1 s chunk costs 2 s of generation (RTF 2). */
    private class FakeEngine(override val id: String, private val clock: Clock, val fail: Boolean = false) : VoiceCloneEngine {
        override val languages = setOf(Lang.EN, Lang.HI)
        override val sampleRate = 1000
        var loads = 0
        var unloads = 0
        var lastSteps = 0
        override suspend fun load() { loads++; clock.ns += 500_000_000 }
        override fun unload() { unloads++ }
        override fun synthesize(text: String, ref: ReferenceClip, params: SynthParams): Flow<FloatArray> = flow {
            lastSteps = params.numSteps
            if (fail) error("boom")
            repeat(2) {
                clock.ns += 2_000_000_000
                emit(FloatArray(1000))
            }
        }
    }

    private class FakeEnv(val clock: Clock, val missing: Map<String, List<String>> = emptyMap(), val resetOk: Boolean = true) : BenchEnv {
        val engines = mutableMapOf<String, FakeEngine>()
        var released = 0
        override fun missing(engineId: String) = missing[engineId].orEmpty()
        override suspend fun acquireCold(engineId: String): VoiceCloneEngine =
            engines.getOrPut(engineId) { FakeEngine(engineId, clock, fail = engineId == "bad") }.also { it.load() }
        override fun release() { released++ }
        override fun nowNanos() = clock.ns
        override fun resetPeakRss() = resetOk
        override fun peakRssKb() = 300L * 1024
        override suspend fun similarity(ref: ReferenceClip, out: FloatArray, outRate: Int) = 0.75
    }

    private val refs = mapOf(Lang.EN to ReferenceClip(Lang.EN, "en.wav", "hi"), Lang.HI to ReferenceClip(Lang.HI, "hi.wav", "नमस्ते"))

    @Test
    fun measuresColdLoad_firstAudio_rtf() = runBlocking<Unit> {
        val env = FakeEnv(Clock())
        val rows = BenchRunner(env).run(listOf(BenchCase("zipvoice-en", Lang.EN, 4, "Hello there.")), refs).toList()
        val r = rows.single()
        assertEquals("ok", r.status)
        assertEquals(500L, r.coldLoadMs)
        assertEquals(2000L, r.firstAudioMs)
        assertEquals(4000L, r.totalMs)
        assertEquals(2.0, r.audioSec, 1e-9)
        assertEquals(2.0, r.rtf, 1e-9)
        assertEquals(300.0, r.peakRssMb, 1e-9)
        assertTrue(r.rssReset)
        assertEquals(0.75, r.similarity, 1e-9)
        assertEquals(4, env.engines.getValue("zipvoice-en").lastSteps)
        assertEquals(1, env.released)
    }

    @Test
    fun missingPacks_skipped_othersRun() = runBlocking<Unit> {
        val env = FakeEnv(Clock(), missing = mapOf("indicf5-hi" to listOf("indicf5-hi")))
        val rows = BenchRunner(env).run(
            listOf(BenchCase("indicf5-hi", Lang.HI, 16, "नमस्ते।"), BenchCase("dhvaani-hi", Lang.HI, 8, "नमस्ते।")), refs,
        ).toList()
        assertEquals(listOf("skipped", "ok"), rows.map { it.status })
        assertEquals("missing packs: indicf5-hi", rows[0].note)
        assertFalse("indicf5-hi" in env.engines)
    }

    @Test
    fun missingReference_skipped() = runBlocking<Unit> {
        val rows = BenchRunner(FakeEnv(Clock())).run(listOf(BenchCase("dhvaani-hi", Lang.HI, 8, "नमस्ते।")), refs - Lang.HI).toList()
        assertEquals("skipped", rows.single().status)
        assertEquals("voice has no HI recording", rows.single().note)
    }

    @Test
    fun engineFailure_isFailedRow_andContinues() = runBlocking<Unit> {
        val env = FakeEnv(Clock())
        val rows = BenchRunner(env).run(
            listOf(BenchCase("bad", Lang.EN, 4, "x."), BenchCase("zipvoice-en", Lang.EN, 4, "x.")), refs,
        ).toList()
        assertEquals(listOf("failed", "ok"), rows.map { it.status })
        assertEquals("IllegalStateException", rows[0].note)
        assertEquals(2, env.released)
    }

    @Test
    fun rssResetFlagReported() = runBlocking<Unit> {
        val rows = BenchRunner(FakeEnv(Clock(), resetOk = false)).run(listOf(BenchCase("zipvoice-en", Lang.EN, 4, "x.")), refs).toList()
        assertFalse(rows.single().rssReset)
    }

    @Test
    fun defaults_coverThreeEnginesTwoPresets() {
        val d = BenchCases.defaults()
        assertEquals(
            listOf("zipvoice-en" to 4, "zipvoice-en" to 8, "dhvaani-hi" to 8, "dhvaani-hi" to 16, "indicf5-hi" to 8, "indicf5-hi" to 16),
            d.map { it.engineId to it.steps },
        )
        assertTrue(d.filter { it.lang == Lang.HI }.all { it.text == BenchCases.HI_TEXT })
        assertTrue(d.filter { it.lang == Lang.EN }.all { it.text == BenchCases.EN_TEXT })
    }
}
