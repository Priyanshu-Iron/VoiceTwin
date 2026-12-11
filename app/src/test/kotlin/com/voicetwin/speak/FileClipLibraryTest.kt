package com.voicetwin.speak

import com.voicetwin.audio.Pcm
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class FileClipLibraryTest {
    @get:Rule val tmp = TemporaryFolder()

    private var clock = 1_000L
    private val root by lazy { tmp.newFolder("voices").also { File(it, "v1").mkdirs() } }
    private val lib by lazy { FileClipLibrary(root, Dispatchers.Unconfined) { clock++ } }
    private fun pcm(n: Int = 24000) = Pcm(FloatArray(n) { (it % 100) / 200f }, 24000)

    @Test
    fun add_thenListNewestFirst_andLoadTheSameAudio() = runBlocking {
        val a = lib.add("v1", "पहला वाक्य।", "DhVaani", pcm(24000))
        val b = lib.add("v1", "Second one.\nWith a new line.", "ZipVoice", pcm(12000))
        val list = lib.clips("v1").first()
        assertEquals(listOf(b, a), list)
        assertEquals("Second one.\nWith a new line.", list[0].text)
        assertEquals(500L, list[0].durationMs)
        val back = lib.load("v1", a.id)
        assertEquals(24000, back.sampleRate)
        assertEquals(24000, back.samples.size)
        assertEquals(pcm(24000).samples[57], back.samples[57], 1e-3f)
    }

    @Test
    fun clipsLiveInTheVoiceFolder_soDeletingTheVoiceDeletesThem() = runBlocking {
        lib.add("v1", "Hello.", "ZipVoice", pcm())
        assertTrue(File(root, "v1/clips").listFiles()!!.any { it.name.endsWith(".wav") })
        File(root, "v1").deleteRecursively()
        lib.delete("v1", "1-0000abcd") // any change re-reads the folder
        assertEquals(emptyList<Clip>(), lib.clips("v1").first())
    }

    @Test
    fun delete_removesTheClip() = runBlocking {
        val a = lib.add("v1", "Hello.", "ZipVoice", pcm())
        lib.delete("v1", a.id)
        assertEquals(emptyList<Clip>(), lib.clips("v1").first())
        assertFalse(File(root, "v1/clips/${a.id}.wav").exists())
    }

    @Test
    fun keepsOnlyTheNewest() = runBlocking {
        repeat(FileClipLibrary.MAX_PER_VOICE + 2) { lib.add("v1", "Clip $it", "ZipVoice", pcm(240)) }
        val list = lib.clips("v1").first()
        assertEquals(FileClipLibrary.MAX_PER_VOICE, list.size)
        assertEquals("Clip ${FileClipLibrary.MAX_PER_VOICE + 1}", list.first().text)
        assertEquals(FileClipLibrary.MAX_PER_VOICE * 2, File(root, "v1/clips").list()!!.size)
    }

    @Test
    fun aDeletedVoice_keepsNothing_andIdsCannotEscapeTheFolder() {
        assertThrows(IllegalStateException::class.java) { runBlocking { lib.add("gone", "Hi.", "ZipVoice", pcm()) } }
        assertFalse(File(root, "gone").exists())
        assertThrows(IllegalArgumentException::class.java) { runBlocking { lib.load("v1", "../../secret") } }
    }

    @Test
    fun matchScore_isStoredWithTheClip() = runBlocking {
        val a = lib.add("v1", "Hello.\nTwo lines.", "ZipVoice", pcm())
        assertEquals(null, lib.clips("v1").first().single().match)
        lib.setMatch("v1", a.id, 0.81f)
        val back = lib.clips("v1").first().single()
        assertEquals(0.81f, back.match!!, 1e-6f)
        assertEquals("Hello.\nTwo lines.", back.text)
    }

    @Test
    fun clipsKeptBeforeScoring_stillRead() = runBlocking {
        val dir = File(root, "v1/clips").apply { mkdirs() }
        com.voicetwin.audio.Wav.write(File(dir, "5-0000abcd.wav"), FloatArray(240), 24000)
        File(dir, "5-0000abcd.txt").writeText("clip1\nDhVaani\n5\n10\nपुराना")
        val c = lib.clips("v1").first().single()
        assertEquals("पुराना", c.text)
        assertEquals(null, c.match)
    }
}
