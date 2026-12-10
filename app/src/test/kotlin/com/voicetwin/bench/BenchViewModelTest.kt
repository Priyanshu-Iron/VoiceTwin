package com.voicetwin.bench

import com.voicetwin.engine.api.Lang
import com.voicetwin.engine.api.ReferenceClip
import com.voicetwin.engine.api.SynthParams
import com.voicetwin.engine.api.VoiceCloneEngine
import com.voicetwin.engine.api.VoiceProfile
import com.voicetwin.speak.VoiceSource
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class BenchViewModelTest {
    private val main = StandardTestDispatcher()

    @Before fun setUp() = Dispatchers.setMain(main)
    @After fun tearDown() = Dispatchers.resetMain()

    private val voice = VoiceProfile(
        "v1", "Priya",
        mapOf(Lang.HI to ReferenceClip(Lang.HI, "/hi.wav", "नमस्ते"), Lang.EN to ReferenceClip(Lang.EN, "/en.wav", "hello")),
        1L, consentVerified = true,
        prompts = mapOf(Lang.EN to ReferenceClip(Lang.EN, "/en_prompt.wav", "hello")),
    )

    /** Engine whose second case blocks on [gate] so cancellation can be tested mid-run. */
    private class FakeEnv : BenchEnv {
        var gate: CompletableDeferred<Unit>? = null
        var calls = 0
        val refsUsed = mutableListOf<String>()
        override fun missing(engineId: String) = emptyList<String>()
        override suspend fun acquireCold(engineId: String): VoiceCloneEngine = object : VoiceCloneEngine {
            override val id = engineId
            override val languages = setOf(Lang.EN, Lang.HI)
            override val sampleRate = 100
            override suspend fun load() = Unit
            override fun unload() = Unit
            override fun synthesize(text: String, ref: ReferenceClip, params: SynthParams): Flow<FloatArray> = flow {
                refsUsed += ref.wavPath
                if (++calls == 2) gate?.await()
                emit(FloatArray(100))
            }
        }
        override fun release() = Unit
        override fun nowNanos() = 0L
        override fun resetPeakRss() = true
        override fun peakRssKb() = 1024L
        override suspend fun similarity(ref: ReferenceClip, out: FloatArray, outRate: Int) = 0.7
    }

    private class FakeExporter : BenchExporter {
        var fail = false
        var exported: List<BenchResult>? = null
        override suspend fun export(device: Map<String, String>, rows: List<BenchResult>): List<String> {
            if (fail) error("disk")
            exported = rows
            return listOf("content://csv", "content://json")
        }
    }

    private val cases = listOf(
        BenchCase("zipvoice-en", Lang.EN, 4, "a."),
        BenchCase("dhvaani-hi", Lang.HI, 8, "b।"),
        BenchCase("indicf5-hi", Lang.HI, 16, "b।"),
    )

    private fun vm(voices: List<VoiceProfile>, env: FakeEnv = FakeEnv(), exporter: FakeExporter = FakeExporter()) =
        BenchViewModel(VoiceSource { MutableStateFlow(voices) }, env, exporter, DeviceInfo { mapOf("model" to "test") }, cases)

    @Test
    fun noVoices_showsCreateFirst() = runTest(main) {
        val m = vm(emptyList())
        advanceUntilIdle()
        assertEquals(emptyList<VoiceProfile>(), m.ui.value.voices)
        assertFalse(m.ui.value.canRun)
    }

    @Test
    fun selectsFirstVoice() = runTest(main) {
        val m = vm(listOf(voice))
        advanceUntilIdle()
        assertEquals("v1", m.ui.value.selected)
        assertTrue(m.ui.value.canRun)
    }

    @Test
    fun run_streamsRows_thenDone_usingPrompts() = runTest(main) {
        val env = FakeEnv()
        val m = vm(listOf(voice), env)
        advanceUntilIdle()
        m.run()
        assertTrue(m.ui.value.running)
        assertEquals(3, m.ui.value.total)
        advanceUntilIdle()
        assertFalse(m.ui.value.running)
        assertEquals(listOf("ok", "ok", "ok"), m.ui.value.rows.map { it.status })
        assertEquals(listOf("/en_prompt.wav", "/hi.wav", "/hi.wav"), env.refsUsed)
    }

    @Test
    fun cancel_keepsCompletedRows() = runTest(main) {
        val env = FakeEnv().apply { gate = CompletableDeferred() }
        val m = vm(listOf(voice), env)
        advanceUntilIdle()
        m.run()
        advanceUntilIdle()
        assertEquals(1, m.ui.value.rows.size)
        m.cancel()
        advanceUntilIdle()
        assertFalse(m.ui.value.running)
        assertEquals(listOf("zipvoice-en"), m.ui.value.rows.map { it.case.engineId })
        assertEquals("Benchmark stopped.", m.ui.value.message)
    }

    @Test
    fun export_emitsShareUris() = runTest(main) {
        val ex = FakeExporter()
        val m = vm(listOf(voice), exporter = ex)
        advanceUntilIdle()
        m.run()
        advanceUntilIdle()
        val shared = async { m.shares.first() }
        m.export()
        advanceUntilIdle()
        assertEquals(listOf("content://csv", "content://json"), shared.await())
        assertEquals(3, ex.exported!!.size)
    }

    @Test
    fun export_failure_showsMessage() = runTest(main) {
        val m = vm(listOf(voice), exporter = FakeExporter().apply { fail = true })
        advanceUntilIdle()
        m.run()
        advanceUntilIdle()
        m.export()
        advanceUntilIdle()
        assertEquals("Could not export the results.", m.ui.value.message)
    }

    @Test
    fun export_nothingYet_isDisabled() = runTest(main) {
        val m = vm(listOf(voice))
        advanceUntilIdle()
        assertFalse(m.ui.value.canExport)
    }
}
