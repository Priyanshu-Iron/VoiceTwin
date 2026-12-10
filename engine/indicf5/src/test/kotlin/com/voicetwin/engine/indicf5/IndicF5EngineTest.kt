package com.voicetwin.engine.indicf5

import com.voicetwin.engine.api.Lang
import com.voicetwin.engine.api.MissingModelException
import com.voicetwin.engine.api.PackPaths
import com.voicetwin.engine.api.ReferenceClip
import com.voicetwin.engine.api.SynthParams
import java.io.File
import kotlin.math.sqrt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class IndicF5EngineTest {
    @get:Rule val tmp = TemporaryFolder()

    private class FakeBackend(val melValue: Float = 7f, val vocodeValue: Float = 0.5f) : IndicF5Backend {
        val times = mutableListOf<Float>()
        val texts = mutableListOf<LongArray>()
        var melCalls = 0
        var melInputRms = 0.0
        var vocodeFrames = mutableListOf<Int>()
        var vocodeFirstFrame: FloatArray? = null
        var onVelocity: (Int) -> Unit = {}
        var released = false

        override fun mel(audio24k: FloatArray): FloatArray {
            melCalls++
            melInputRms = sqrt(audio24k.sumOf { it.toDouble() * it } / audio24k.size)
            return FloatArray((audio24k.size / 256 + 1) * 100) { melValue }
        }

        override fun velocity(x: FloatArray, cond: FloatArray, text: LongArray, frames: Int, t: Float): FloatArray {
            times += t
            texts += text.copyOf()
            onVelocity(times.size)
            return FloatArray(x.size)
        }

        override fun vocode(mel: FloatArray, frames: Int): FloatArray {
            vocodeFrames += frames
            vocodeFirstFrame = mel.copyOfRange(0, 100)
            return FloatArray(256 * (frames - 1)) { vocodeValue }
        }

        override fun release() { released = true }
    }

    private fun files(installed: Set<String> = setOf("indicf5-hi", "vocos-24k")): PackPaths {
        val vocab = File(tmp.root, "vocab.txt").apply { if (!exists()) writeText(" \n.\nक\nन\nम\n", Charsets.UTF_8) }
        return PackPaths { p, f -> if (p !in installed) null else if (f == "vocab.txt") vocab else File(tmp.root, f) }
    }

    private fun engine(fake: FakeBackend, refAmp: Float = 0.3f, refSec: Float = 3f, installed: Set<String> = setOf("indicf5-hi", "vocos-24k")) =
        IndicF5Engine(
            files(installed),
            factory = { fake },
            readRef = { FloatArray((refSec * 24000).toInt()) { i -> refAmp * kotlin.math.sin(i * 0.05f) } to 24000 },
            compute = Dispatchers.Unconfined,
            seed = 1L,
        )

    private val ref = ReferenceClip(Lang.HI, "/ref.wav", "कमन")

    @Test
    fun schedule_matchesSway() {
        val want = floatArrayOf(0.0000000f, 0.0192147f, 0.0761205f, 0.1685304f, 0.2928932f, 0.4444298f, 0.6173165f, 0.8049098f, 1.0000000f)
        assertArrayEquals(want, IndicF5Engine.schedule(8), 1e-6f)
    }

    @Test
    fun velocityCalledStepsTimes_withScheduleTimes() = runBlocking {
        val fake = FakeBackend()
        engine(fake).synthesize("नमक", ref, SynthParams(8)).toList()
        assertArrayEquals(IndicF5Engine.schedule(8).copyOf(8), fake.times.toFloatArray(), 0f)
    }

    @Test
    fun textIsIdsThenMinusOne() = runBlocking {
        val fake = FakeBackend()
        engine(fake).synthesize("नमक", ref, SynthParams(4)).toList()
        val text = fake.texts.first()
        // "कमन" -> "कमन.  " + "नमक": क=2 म=4 न=3 .=1 " "=0 " "=0 न म क
        assertArrayEquals(longArrayOf(2, 4, 3, 1, 0, 0, 3, 4, 2), text.copyOf(9))
        assertTrue(text.drop(9).all { it == -1L })
    }

    @Test
    fun condFramesKept_andDecodeSkipsRefFrames() = runBlocking {
        val fake = FakeBackend(melValue = 7f)
        engine(fake, refSec = 3f).synthesize("नमक", ref, SynthParams(4)).toList()
        val refFrames = 72000 / 256
        val total = fake.texts.first().size
        assertEquals(total - refFrames, fake.vocodeFrames.single())
        // frame refFrames is still a cond frame (cond has N/256+1 frames) -> the mel value, not noise
        assertTrue(fake.vocodeFirstFrame!!.all { it == 7f })
    }

    @Test
    fun quietReference_isBoosted_andOutputRescaled() = runBlocking {
        val fake = FakeBackend(vocodeValue = 1f)
        val out = engine(fake, refAmp = 0.01f).synthesize("नमक", ref, SynthParams(4)).toList().single()
        assertEquals(0.1, fake.melInputRms, 1e-3)
        val refRms = 0.01 / sqrt(2.0)
        assertEquals(refRms / 0.1, out[10].toDouble(), 2e-3)
    }

    @Test
    fun loudReference_untouched() = runBlocking {
        val fake = FakeBackend(vocodeValue = 1f)
        val out = engine(fake, refAmp = 0.5f).synthesize("नमक", ref, SynthParams(4)).toList().single()
        assertEquals(0.5 / sqrt(2.0), fake.melInputRms, 2e-3)
        assertEquals(1f, out[10], 0f)
    }

    @Test
    fun cancel_stopsBetweenSteps() = runBlocking {
        val fake = FakeBackend()
        val job = launch(Dispatchers.Default) {
            engine(fake).synthesize("नमक", ref, SynthParams(16)).toList()
        }
        fake.onVelocity = { n -> if (n == 3) job.cancel() }
        job.join()
        assertEquals(3, fake.times.size)
        assertTrue(fake.vocodeFrames.isEmpty())
    }

    @Test
    fun missing_listsBothPacks() {
        assertEquals(listOf("indicf5-hi", "vocos-24k"), engine(FakeBackend(), installed = emptySet()).missing())
        assertEquals(listOf("vocos-24k"), engine(FakeBackend(), installed = setOf("indicf5-hi")).missing())
        assertThrows(MissingModelException::class.java) {
            runBlocking { engine(FakeBackend(), installed = emptySet()).synthesize("नमक", ref, SynthParams(4)).toList() }
        }
    }

    @Test
    fun oneChunkPerSentence_refMelComputedOnce() = runBlocking {
        val fake = FakeBackend()
        val chunks = engine(fake).synthesize("नमक। कमन।", ref, SynthParams(4)).toList()
        assertEquals(2, chunks.size)
        assertEquals(1, fake.melCalls)
        assertEquals(8, fake.times.size)
    }

    @Test
    fun unload_releasesBackend() = runBlocking {
        val fake = FakeBackend()
        val e = engine(fake)
        e.synthesize("नमक", ref, SynthParams(4)).toList()
        e.unload()
        assertTrue(fake.released)
    }
}
