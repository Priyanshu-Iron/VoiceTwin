package com.voicetwin.engine.zipvoice

import com.voicetwin.engine.api.Lang
import com.voicetwin.engine.api.MissingModelException
import com.voicetwin.engine.api.PackPaths
import com.voicetwin.engine.api.ReferenceClip
import com.voicetwin.engine.api.SynthParams
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ZipVoiceEngineTest {
    private val dir = createTempDirectory()

    private class FakeBackend(val loop: Boolean = false) : TtsBackend {
        val requests = CopyOnWriteArrayList<TtsRequest>()
        @Volatile var released = false
        @Volatile var stoppedByCallback = false

        override fun generate(req: TtsRequest, keepGoing: () -> Boolean): FloatArray {
            requests += req
            if (loop) {
                while (keepGoing()) Thread.sleep(5)
                stoppedByCallback = true
                return FloatArray(0)
            }
            return FloatArray(10) { requests.size.toFloat() }
        }

        override fun release() { released = true }
    }

    private fun engine(
        variant: ZipVoiceVariant,
        installed: Boolean = true,
        backends: MutableList<FakeBackend> = mutableListOf(),
        loop: Boolean = false,
    ): ZipVoiceEngine {
        val paths = PackPaths { pack, file ->
            if (!installed) null else File(dir, "$pack/$file").also {
                it.parentFile!!.mkdirs()
                if (!it.exists()) it.writeText(
                    when {
                        file == "tokens.txt" -> "र\t1\nा\t2\nम\t3\n.\t4\n \t5\n"
                        file.endsWith("lexicon-en-us.txt") -> "one || w ʌ n\ntwo || t uː\nthree || θ ɹ iː\nhello || h ə l oʊ\nthere || ð ɛ ɹ\nis || ɪ z\n"
                        else -> "x"
                    },
                    Charsets.UTF_8,
                )
            }
        }
        return ZipVoiceEngine(
            variant, paths,
            factory = { _, files -> assertTrue(files.values.all { it.isFile }); FakeBackend(loop).also { backends += it } },
            readRef = { FloatArray(24000) to 24000 },
            compute = Dispatchers.Default,
        )
    }

    private val enRef = ReferenceClip(Lang.EN, "/ref_en.wav", "hello there")
    private val hiRef = ReferenceClip(Lang.HI, "/ref_hi.wav", "राम राम")

    @Test
    fun english_spellsOutWordsTheLexiconLacks_inTextAndPromptText_hindiUntouched() = runBlocking {
        val en = mutableListOf<FakeBackend>()
        engine(ZipVoiceVariant.EN, backends = en)
            .synthesize("Priyanshu is one.", ReferenceClip(Lang.EN, "/ref_en.wav", "hello Priyanshu"), SynthParams(4)).toList()
        val req = en.single().requests.single()
        val chain = UnknownWords(emptySet()).rewrite("Priyanshu")
        assertEquals("$chain is one.", req.text)
        assertEquals("hello $chain", req.refText)

        val hi = mutableListOf<FakeBackend>()
        engine(ZipVoiceVariant.HI, backends = hi).synthesize("Priyanshu राम.", hiRef, SynthParams(8)).toList()
        assertEquals("Priyanshu राम.", hi.single().requests.single().text)
    }

    @Test
    fun guidance_englishFollowsTheVoiceHarder_dhvaaniKeepsTheDefault() {
        // Measured on the user's voice: 0.55 -> 0.66 voice match at the same speed (see ZipVoiceVariant).
        assertEquals(3.0f, ZipVoiceVariant.EN.guidance, 0f)
        assertEquals(1.0f, ZipVoiceVariant.HI.guidance, 0f)
    }

    @Test
    fun emitsOneChunkPerSentence_inOrder() = runBlocking {
        val backends = mutableListOf<FakeBackend>()
        val chunks = engine(ZipVoiceVariant.EN, backends = backends)
            .synthesize("One. Two? Three", enRef, SynthParams(4)).toList()
        assertEquals(3, chunks.size)
        assertEquals(listOf(1f, 2f, 3f), chunks.map { it[0] })
        assertEquals(listOf("One.", "Two?", "Three"), backends.single().requests.map { it.text })
    }

    @Test
    fun en_passesNullTokens_hi_passesPromptAndSentenceTokens() = runBlocking {
        val en = mutableListOf<FakeBackend>()
        engine(ZipVoiceVariant.EN, backends = en).synthesize("Hi.", enRef, SynthParams(4)).toList()
        assertNull(en.single().requests.single().tokens)
        assertEquals("hello there", en.single().requests.single().refText)

        val hi = mutableListOf<FakeBackend>()
        engine(ZipVoiceVariant.HI, backends = hi).synthesize("राम", hiRef, SynthParams(8)).toList()
        val t = hi.single().requests.single().tokens!!
        assertEquals(2, t.size)
        assertArrayEquals(arrayOf("र", "ा", "म", " ", "र", "ा", "म", "."), t[0])
        assertArrayEquals(arrayOf("र", "ा", "म", "."), t[1])
    }

    @Test
    fun passesStepsSpeedAndReference() = runBlocking {
        val b = mutableListOf<FakeBackend>()
        engine(ZipVoiceVariant.EN, backends = b).synthesize("Hi.", enRef, SynthParams(16, speed = 1.2f)).toList()
        val r = b.single().requests.single()
        assertEquals(16, r.numSteps)
        assertEquals(1.2f, r.speed)
        assertEquals(24000, r.refSampleRate)
        assertEquals(24000, r.refAudio.size)
    }

    @Test
    fun cancel_stopsBackend() = runBlocking {
        val b = mutableListOf<FakeBackend>()
        val e = engine(ZipVoiceVariant.EN, backends = b, loop = true)
        val job = launch(Dispatchers.Default) { e.synthesize("Long.", enRef, SynthParams(4)).toList() }
        while (b.isEmpty() || b[0].requests.isEmpty()) delay(5)
        delay(50)
        withTimeout(1000) { job.cancelAndJoin() }
        while (!b[0].stoppedByCallback) delay(5)
        assertTrue(b[0].stoppedByCallback)
    }

    @Test
    fun missingPacks_loadThrows() = runBlocking {
        val e = engine(ZipVoiceVariant.HI, installed = false)
        assertEquals(listOf("dhvaani-hi", "vocos-24k"), e.missing())
        val ex = assertThrows(MissingModelException::class.java) { runBlocking { e.load() } }
        assertEquals(listOf("dhvaani-hi", "vocos-24k"), ex.packIds)
    }

    @Test
    fun unload_releasesBackend_andNextSynthesizeReloads() = runBlocking {
        val b = mutableListOf<FakeBackend>()
        val e = engine(ZipVoiceVariant.EN, backends = b)
        e.load()
        e.load()
        assertEquals(1, b.size)
        e.unload()
        assertTrue(b[0].released)
        e.synthesize("Hi.", enRef, SynthParams(4)).toList()
        assertEquals(2, b.size)
    }

    @Test
    fun blankText_emitsNothing() = runBlocking {
        val b = mutableListOf<FakeBackend>()
        assertTrue(engine(ZipVoiceVariant.EN, backends = b).synthesize("  ", enRef, SynthParams(4)).toList().isEmpty())
    }

    @Test
    fun variantMetadata() {
        val e = engine(ZipVoiceVariant.HI)
        assertEquals("dhvaani-hi", e.id)
        assertEquals(setOf(Lang.HI), e.languages)
        assertEquals(24000, e.sampleRate)
        assertEquals(listOf("zipvoice-en", "vocos-24k"), ZipVoiceVariant.EN.packs)
    }

    private fun createTempDirectory(): File = kotlin.io.path.createTempDirectory("zv").toFile().apply { deleteOnExit() }
}
