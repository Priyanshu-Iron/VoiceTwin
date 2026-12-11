package com.voicetwin.asr

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.voicetwin.audio.Wav
import com.voicetwin.engine.api.Lang
import java.io.File
import kotlin.math.sqrt
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Needs `tools/push_test_models.py --serial <device>` first (models under /data/local/tmp/voicetwin). */
@RunWith(AndroidJUnit4::class)
class AsrInstrumentedTest {
    private val root = File("/data/local/tmp/voicetwin")
    private val factory = AsrFactory { pack, file -> File(root, "$pack/$file").takeIf { it.canRead() } }

    @After fun tearDown() = factory.release()

    private fun clip(name: String): FloatArray {
        val pcm = Wav.read(File(root, "test/$name"))
        assertEquals(16000, pcm.sampleRate)
        return pcm.samples
    }

    private fun text(name: String) = File(root, "test/$name").readText().trim()

    @Test
    fun testFiles_readableAndModelsInstalled() {
        assertTrue("pushed clips not readable", File(root, "test/en.wav").canRead())
        assertEquals(emptyList<String>(), factory.missing())
    }

    @Test
    fun vad_findsSpeechInEnglishWav() = runBlocking {
        val x = clip("en.wav")
        val segs = factory.detector().segments(x)
        assertTrue(segs.isNotEmpty())
        val speech = segs.sumOf { it.last - it.first + 1 }.toDouble() / x.size
        assertTrue("speech fraction $speech", speech in 0.6..1.0)
    }

    @Test
    fun vad_silence_noSegments() = runBlocking {
        assertEquals(emptyList<IntRange>(), factory.detector().segments(FloatArray(3 * 16000)))
    }

    @Test
    fun omniAsr_transcribesEnglish() = runBlocking {
        val t = factory.transcriber().transcribe(clip("en.wav"), 16000, Lang.EN)
        val c = cer(norm(text("en.txt")), norm(t.text))
        assertTrue("cer $c: '${t.text}'", c < 0.15)
        assertEquals(Lang.EN, t.lang)
    }

    @Test
    fun omniAsr_transcribesHindi() = runBlocking {
        assumeTrue("no Hindi test clip pushed", File(root, "test/hi.wav").canRead())
        val t = factory.transcriber().transcribe(clip("hi.wav"), 16000, Lang.HI)
        val c = cer(norm(text("hi.txt")), norm(t.text))
        assertTrue("cer $c: '${t.text}'", c < 0.2)
    }

    @Test
    fun embedder_sameSpeakerHalves_above06() = runBlocking {
        val x = clip("en.wav")
        val e = factory.embedder()
        val a = e.embed(x.copyOfRange(0, x.size / 2))
        val b = e.embed(x.copyOfRange(x.size / 2, x.size))
        val other = e.embed(clip("en2.wav"))
        assertTrue(a.isNotEmpty() && a.size == b.size)
        val same = cos(a, b)
        val diff = cos(a, other)
        assertTrue("same $same", same > 0.6f)
        assertTrue("same $same vs other $diff", same > diff)
    }

    @Test
    fun transcriber_reusedAcrossLanguages() = runBlocking {
        val tr = factory.transcriber()
        val x = clip("en.wav").copyOfRange(0, 3 * 16000)
        tr.transcribe(x, 16000, Lang.HI)
        tr.transcribe(x, 16000, Lang.EN)
        val t = tr.transcribe(x, 16000, Lang.HI)
        assertEquals(Lang.HI, t.lang)
    }

    private fun norm(s: String) = s.lowercase().replace(Regex("[\\p{P}\\p{S}]"), " ").replace(Regex("\\s+"), " ").trim()

    private fun cer(ref: String, hyp: String): Double {
        val d = IntArray(hyp.length + 1) { it }
        for (i in 1..ref.length) {
            var prev = d[0]
            d[0] = i
            for (j in 1..hyp.length) {
                val tmp = d[j]
                d[j] = minOf(d[j] + 1, d[j - 1] + 1, prev + if (ref[i - 1] == hyp[j - 1]) 0 else 1)
                prev = tmp
            }
        }
        return d[hyp.length].toDouble() / maxOf(1, ref.length)
    }

    private fun cos(a: FloatArray, b: FloatArray): Float {
        var ab = 0.0; var aa = 0.0; var bb = 0.0
        for (i in a.indices) { ab += a[i] * b[i]; aa += a[i] * a[i]; bb += b[i] * b[i] }
        return (ab / sqrt(aa * bb)).toFloat()
    }
}
