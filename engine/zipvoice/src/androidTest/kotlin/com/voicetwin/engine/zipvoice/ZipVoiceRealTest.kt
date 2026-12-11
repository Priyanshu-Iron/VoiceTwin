package com.voicetwin.engine.zipvoice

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
 * End-to-end cloning with the real models (spec §11 P3 acceptance, automated): the output must be
 * intelligible (Omnilingual CER) and sound like the reference speaker (WeSpeaker cosine).
 * Needs `tools/push_test_models.py --serial <device>` first.
 */
@RunWith(AndroidJUnit4::class)
class ZipVoiceRealTest {
    private val root = File("/data/local/tmp/voicetwin")
    private val paths = PackPaths { pack, file -> File(root, "$pack/$file").takeIf { it.canRead() } }
    private val asr = AsrFactory(paths)
    private val tmp = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir

    @After fun tearDown() = asr.release()

    @Test
    fun en_speaksInClonedVoice() = check(
        ZipVoiceVariant.EN, Lang.EN, "en", steps = 4,
        text = "The quick brown fox jumps over the lazy dog.",
    )

    @Test
    fun hi_speaksInClonedVoice() = check(
        ZipVoiceVariant.HI, Lang.HI, "hi", steps = 8,
        text = "भारत एक विशाल देश है जहाँ अनेक भाषाएँ बोली जाती हैं।",
    )

    /** sherpa-onnx used to skip words its lexicon lacks: "Priyanshu is my papa" came out as "is my papa". */
    @Test
    fun en_saysWordsTheLexiconLacks() = runBlocking {
        val engine = ZipVoiceEngine(ZipVoiceVariant.EN, paths)
        assumeTrue("packs not pushed: ${engine.missing()}", engine.missing().isEmpty())
        val ref16 = Wav.read(File(root, "test/en.wav")).samples
        val refFile = File(tmp, "ref_en.wav").also { Wav.write(it, Resampler.resample(ref16, 16000, 24000), 24000) }
        val ref = ReferenceClip(Lang.EN, refFile.absolutePath, File(root, "test/en.txt").readText().trim().lowercase())
        suspend fun seconds(text: String) =
            engine.synthesize(text, ref, SynthParams(4)).toList().sumOf { it.size } / 24000.0
        val without = seconds("Is my papa.")
        val with = seconds("Priyanshu is my papa.")
        val hinglish = seconds("Accha, chalo khana kha lete hain.")
        engine.unload()
        Log.i("ZipVoiceRealTest", "unknown words: without=${"%.2f".format(without)}s with=${"%.2f".format(with)}s hinglish=${"%.2f".format(hinglish)}s")
        assertTrue("name not spoken: $without s vs $with s", with >= without + 0.4)
        assertTrue("Hinglish mostly skipped: $hinglish s", hinglish >= 1.5)
    }

    private fun check(variant: ZipVoiceVariant, lang: Lang, clip: String, steps: Int, text: String) = runBlocking {
        val engine = ZipVoiceEngine(variant, paths)
        assumeTrue("packs not pushed: ${engine.missing()}", engine.missing().isEmpty())
        val ref16 = Wav.read(File(root, "test/$clip.wav")).samples
        val refFile = File(tmp, "ref_$clip.wav").also { Wav.write(it, Resampler.resample(ref16, 16000, 24000), 24000) }
        val refText = File(root, "test/$clip.txt").readText().trim().let { if (lang == Lang.EN) it.lowercase() else it }

        val tLoad = System.nanoTime()
        engine.load()
        val loadMs = (System.nanoTime() - tLoad) / 1_000_000
        val t0 = System.nanoTime()
        val out = engine.synthesize(text, ReferenceClip(lang, refFile.absolutePath, refText), SynthParams(steps)).toList()
            .fold(FloatArray(0)) { a, b -> a + b }
        val genMs = (System.nanoTime() - t0) / 1_000_000
        engine.unload()
        assertTrue("no audio", out.size > 24000 / 2)

        val out16 = Resampler.resample(out, 24000, 16000)
        val hyp = asr.transcriber().transcribe(out16, 16000, lang).text
        val c = cer(ConsentText.normalize(text), ConsentText.normalize(hyp))
        val sim = SpeakerCheck.cosine(asr.embedder().embed(ref16), asr.embedder().embed(out16))
        val rtf = genMs / 1000.0 / (out.size / 24000.0)
        Log.i("ZipVoiceRealTest", "${variant.name} steps=$steps load=${loadMs}ms gen=${genMs}ms dur=${"%.2f".format(out.size / 24000.0)}s rtf=${"%.2f".format(rtf)} cer=${"%.3f".format(c)} sim=${"%.3f".format(sim)}")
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
