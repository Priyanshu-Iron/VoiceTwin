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

    private fun take(lang: Lang, cer: Float = 0.05f, sim: Float? = if (lang == Lang.EN) 0.8f else null, text: String = "hello there") =
        NewTake(
            lang = lang, ref24k = FloatArray(24000) { 0.1f }, raw48k = FloatArray(48000) { 0.05f },
            refText = text, asrText = text, consentSentence = "consent $lang", consentCer = cer,
            speakerSim = sim, snrDb = 30f, speechSec = 5f,
        )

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
}
