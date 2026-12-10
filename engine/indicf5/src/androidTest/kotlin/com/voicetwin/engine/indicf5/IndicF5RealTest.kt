package com.voicetwin.engine.indicf5

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.voicetwin.asr.AsrFactory
import com.voicetwin.audio.Resampler
import com.voicetwin.audio.Wav
import com.voicetwin.engine.api.Lang
import com.voicetwin.engine.api.PackPaths
import com.voicetwin.engine.api.ReferenceClip
import com.voicetwin.engine.api.SynthParams
import com.voicetwin.safety.ConsentText
import com.voicetwin.safety.SpeakerCheck
import java.io.File
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * IndicF5 end to end with the exported pack (P6 acceptance: Hindi output on the emulator): intelligible
 * (Omnilingual CER) and in the reference voice (WeSpeaker cosine). Needs `tools/export_indicf5.py` and
 * `tools/push_test_models.py --serial <device>` first.
 */
@RunWith(AndroidJUnit4::class)
class IndicF5RealTest {
    private val root = File("/data/local/tmp/voicetwin")
    private val paths = PackPaths { pack, file -> File(root, "$pack/$file").takeIf { it.canRead() } }
    private val asr = AsrFactory(paths)
    private val tmp = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir

    @After fun tearDown() = asr.release()

    @Test
    fun hindi_speaksInClonedVoice() = runBlocking {
        val engine = IndicF5Engine(paths, seed = 0L)
        assumeTrue("packs not pushed: ${engine.missing()}", engine.missing().isEmpty())
        val ref16 = Wav.read(File(root, "test/hi.wav")).samples
        val refFile = File(tmp, "ref_hi_f5.wav").also { Wav.write(it, Resampler.resample(ref16, 16000, 24000), 24000) }
        val refText = File(root, "test/hi.txt").readText().trim()
        val text = "भारत एक विशाल देश है।"
        val steps = 8

        val tLoad = System.nanoTime()
        engine.load()
        val loadMs = (System.nanoTime() - tLoad) / 1_000_000
        val t0 = System.nanoTime()
        val out = engine.synthesize(text, ReferenceClip(Lang.HI, refFile.absolutePath, refText), SynthParams(steps)).toList()
            .fold(FloatArray(0)) { a, b -> a + b }
        val genMs = (System.nanoTime() - t0) / 1_000_000
        engine.unload()
        assertTrue("no audio", out.size > 24000 / 2)

        val out16 = Resampler.resample(out, 24000, 16000)
        val hyp = asr.transcriber().transcribe(out16, 16000, Lang.HI).text
        val c = cer(ConsentText.normalize(text), ConsentText.normalize(hyp))
        val sim = SpeakerCheck.cosine(asr.embedder().embed(ref16), asr.embedder().embed(out16))
        val rtf = genMs / 1000.0 / (out.size / 24000.0)
        Log.i("IndicF5RealTest", "steps=$steps load=${loadMs}ms gen=${genMs}ms dur=${"%.2f".format(out.size / 24000.0)}s rtf=${"%.2f".format(rtf)} cer=${"%.3f".format(c)} sim=${"%.3f".format(sim)}")
        assertTrue("cer $c", c < 0.35)
        assertTrue("speaker similarity $sim", sim >= 0.5f)
    }

    private fun cer(ref: String, hyp: String): Float {
        val r = ref.codePoints().toArray()
        val h = hyp.codePoints().toArray()
        var prev = IntArray(h.size + 1) { it }
        var cur = IntArray(h.size + 1)
        for (i in 1..r.size) {
            cur[0] = i
            for (j in 1..h.size) cur[j] = minOf(prev[j - 1] + if (r[i - 1] == h[j - 1]) 0 else 1, prev[j] + 1, cur[j - 1] + 1)
            val t = prev; prev = cur; cur = t
        }
        return prev[h.size].toFloat() / maxOf(1, r.size)
    }
}
