package com.voicetwin.speak

import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.voicetwin.audio.Wav
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OutputStoreTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private val store = MediaStoreOutputStore(ctx)
    private val samples = FloatArray(4800) { kotlin.math.sin(it * 0.05).toFloat() * 0.3f }

    private fun bytes(uri: String) = checkNotNull(ctx.contentResolver.openInputStream(Uri.parse(uri))).use { it.readBytes() }

    @Test
    fun save_insertsNamedWavWithComment() = runBlocking {
        val clip = store.save(samples, 24000)
        try {
            assertTrue(clip.displayName, Regex("""VoiceTwin_\d{8}_\d{6}_AI-generated\.wav""").matches(clip.displayName))
            val raw = bytes(clip.uri)
            assertTrue(String(raw, Charsets.US_ASCII).contains("ICMT"))
            assertTrue(String(raw, Charsets.US_ASCII).contains(OutputNames.COMMENT))
            val f = File(ctx.cacheDir, "back.wav").apply { writeBytes(raw) }
            assertEquals(samples.size, Wav.read(f).samples.size)
            f.delete()
            if (Build.VERSION.SDK_INT >= 29) {
                ctx.contentResolver.query(Uri.parse(clip.uri), arrayOf(MediaStore.MediaColumns.RELATIVE_PATH, MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)!!.use { c ->
                    assertTrue(c.moveToFirst())
                    assertEquals("Music/VoiceTwin/", c.getString(0))
                    assertEquals(clip.displayName, c.getString(1))
                }
            }
        } finally {
            ctx.contentResolver.delete(Uri.parse(clip.uri), null, null)
        }
    }

    @Test
    fun shareCopy_isReadableThroughProvider_andReplacesOld() = runBlocking {
        val a = store.shareCopy(samples, 24000)
        Thread.sleep(1100)
        val b = store.shareCopy(samples, 24000)
        assertTrue(bytes(b.uri).size > 44)
        assertEquals(1, File(ctx.cacheDir, "share").listFiles()!!.size)
        assertTrue(a.uri.startsWith("content://${ctx.packageName}.files/"))
    }
}
