package com.voicetwin.voices

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.voicetwin.audio.Wav
import com.voicetwin.engine.api.Lang
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class VoiceRepositoryTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var db: VoiceDb
    private lateinit var root: File
    private lateinit var repo: VoiceRepository

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ctx, VoiceDb::class.java).build()
        root = File(ctx.cacheDir, "voices-test-${System.nanoTime()}").apply { mkdirs() }
        repo = VoiceRepository(db, root)
    }

    @After
    fun tearDown() {
        db.close()
        root.deleteRecursively()
    }

    private fun take(
        lang: Lang, cer: Float = 0.05f, sim: Float? = if (lang == Lang.EN) 0.8f else null, text: String = "hello there",
        prompt: IntRange? = null, promptAsr: String? = null,
    ) =
        NewTake(
            lang = lang, ref24k = FloatArray(24000) { 0.1f }, raw48k = FloatArray(48000) { 0.05f },
            refText = text, asrText = text, consentSentence = "consent $lang", consentCer = cer,
            speakerSim = sim, snrDb = 30f, speechSec = 5f, promptRange24k = prompt, promptAsr = promptAsr,
        )

    @Test
    fun savesPromptWavAndAlignedText() = runBlocking {
        val p = repo.save(
            "P",
            listOf(
                take(Lang.HI, text = "मेरी सहमति है कि इस ऐप में", prompt = 6000..17999, promptAsr = "सहमति है कि इस एप"),
                take(Lang.EN),
            ),
        )
        val hi = p.promptFor(Lang.HI)!!
        assertTrue(hi.wavPath.endsWith("prompt_hi_24k.wav"))
        assertEquals(12000, Wav.read(File(hi.wavPath)).samples.size)
        assertEquals("सहमति है कि इस ऐप", hi.text)
        assertEquals(p, repo.voices.first().single())
    }

    @Test
    fun profileWithoutPrompt_fallsBackToRef() = runBlocking {
        val p = repo.save("P", listOf(take(Lang.HI), take(Lang.EN)))
        assertTrue(p.prompts.isEmpty())
        assertEquals(p.refs[Lang.EN], p.promptFor(Lang.EN))
        assertFalse(File(root, "${p.id}/prompt_en_24k.wav").exists())
    }

    @Test
    fun save_writesFilesAndRow_flowEmitsProfile() = runBlocking {
        val p = repo.save("  Priya  ", listOf(take(Lang.HI), take(Lang.EN)))
        assertEquals("Priya", p.name)
        assertTrue(p.consentVerified)
        val hi = p.refs.getValue(Lang.HI)
        assertTrue(hi.wavPath.endsWith("ref_hi_24k.wav"))
        assertEquals(24000, Wav.read(File(hi.wavPath)).sampleRate)
        val dir = File(root, p.id)
        for (f in listOf("ref_hi_24k.wav", "ref_en_24k.wav", "raw_hi_48k.wav", "raw_en_48k.wav", "asr_hi.txt", "asr_en.txt")) {
            assertTrue(f, File(dir, f).isFile)
        }
        assertEquals(48000, Wav.read(File(dir, "raw_en_48k.wav")).sampleRate)
        assertEquals(listOf(p), repo.voices.first())
    }

    @Test
    fun save_rejectsMissingLanguage() {
        assertThrows(IllegalArgumentException::class.java) { runBlocking { repo.save("A", listOf(take(Lang.HI))) } }
    }

    @Test
    fun save_rejectsFailedConsent() {
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { repo.save("A", listOf(take(Lang.HI, cer = 0.3f), take(Lang.EN))) }
        }
    }

    @Test
    fun save_rejectsLowSpeakerSim() {
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { repo.save("A", listOf(take(Lang.HI), take(Lang.EN, sim = 0.3f))) }
        }
    }

    @Test
    fun save_rejectsBlankNameOrText() {
        assertThrows(IllegalArgumentException::class.java) { runBlocking { repo.save(" ", listOf(take(Lang.HI), take(Lang.EN))) } }
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { repo.save("A", listOf(take(Lang.HI, text = " "), take(Lang.EN))) }
        }
    }

    @Test
    fun save_failureLeavesNothing() {
        db.close() // the insert will fail after the files are written
        assertThrows(Exception::class.java) { runBlocking { repo.save("A", listOf(take(Lang.HI), take(Lang.EN))) } }
        assertEquals(emptyList<String>(), root.list()!!.toList())
    }

    @Test
    fun delete_removesRowAndDir() = runBlocking {
        val p = repo.save("A", listOf(take(Lang.HI), take(Lang.EN)))
        repo.delete(p.id)
        assertFalse(File(root, p.id).exists())
        assertEquals(emptyList<Any>(), repo.voices.first())
    }

    @Test
    fun cleanup_removesOrphansAndTmp() = runBlocking {
        val p = repo.save("A", listOf(take(Lang.HI), take(Lang.EN)))
        File(root, "orphan").mkdirs()
        File(root, "x.tmp").mkdirs()
        repo.cleanup()
        assertEquals(listOf(p.id), root.list()!!.toList())
    }

    @Test
    fun replaceTake_swapsOneLanguage_andRemovesTheOldFiles() = runBlocking {
        val p = repo.save("P", listOf(take(Lang.HI, prompt = 6000..17999, promptAsr = "hello"), take(Lang.EN)))
        val oldHi = p.refs.getValue(Lang.HI)
        val oldPrompt = p.promptFor(Lang.HI)!!
        repo.replaceTake(p.id, take(Lang.HI, sim = 0.7f, text = "नया वाक्य यहाँ है", prompt = 0..23999, promptAsr = "नया वाक्य"))
        val q = repo.voices.first().single()
        val hi = q.refs.getValue(Lang.HI)
        assertEquals("नया वाक्य यहाँ है", hi.text)
        assertTrue(hi.wavPath != oldHi.wavPath && File(hi.wavPath).isFile)
        assertEquals(24000, Wav.read(File(q.promptFor(Lang.HI)!!.wavPath)).samples.size)
        assertFalse(File(oldHi.wavPath).exists())
        assertFalse(File(oldPrompt.wavPath).exists())
        assertEquals(p.refs[Lang.EN], q.refs[Lang.EN])
        assertEquals(p.name, q.name)
    }

    @Test
    fun replaceTake_refusesAnotherSpeakerOrFailedConsent_andKeepsTheOldTake() = runBlocking {
        val p = repo.save("P", listOf(take(Lang.HI), take(Lang.EN)))
        assertThrows(IllegalArgumentException::class.java) { runBlocking { repo.replaceTake(p.id, take(Lang.HI, sim = 0.2f)) } }
        assertThrows(IllegalArgumentException::class.java) { runBlocking { repo.replaceTake(p.id, take(Lang.HI, sim = 0.8f, cer = 0.9f)) } }
        assertThrows(IllegalArgumentException::class.java) { runBlocking { repo.replaceTake("nope", take(Lang.HI, sim = 0.8f)) } }
        assertEquals(p, repo.voices.first().single())
        assertEquals(6, File(root, p.id).list()!!.size)
    }
}
