package com.voicetwin.speak

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.voicetwin.audio.Resampler
import com.voicetwin.audio.StreamPlayer
import com.voicetwin.audio.Wav
import com.voicetwin.engine.api.EngineHost
import com.voicetwin.engine.api.Lang
import com.voicetwin.engine.api.PackPaths
import com.voicetwin.engine.api.ReferenceClip
import com.voicetwin.engine.api.SynthParams
import com.voicetwin.engine.api.VoiceProfile
import com.voicetwin.engine.indicf5.IndicF5Engine
import com.voicetwin.engine.zipvoice.ZipVoiceEngine
import com.voicetwin.engine.zipvoice.ZipVoiceVariant
import com.voicetwin.nativelib.OrtSessionFactory
import com.voicetwin.safety.AppId
import com.voicetwin.safety.AudioSealPack
import com.voicetwin.safety.WatermarkDetector
import com.voicetwin.safety.Watermarker
import com.voicetwin.text.TextPlanner
import com.voicetwin.text.Utterance
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import kotlinx.coroutines.flow.first
import org.junit.runner.RunWith

/** The real Speak pipeline (host → engine → streaming player) with pushed models. */
@RunWith(AndroidJUnit4::class)
class SpeakPipelineRealTest {
    private val root = File("/data/local/tmp/voicetwin")
    private val paths = PackPaths { p, f -> File(root, "$p/$f").takeIf { it.canRead() } }
    private val engines = LiveEngines(ZipVoiceEngine(ZipVoiceVariant.EN, paths), ZipVoiceEngine(ZipVoiceVariant.HI, paths), IndicF5Engine(paths))
    private val host = EngineHost(engines.factories())
    private val synth = RealSynthesizer(host, StreamPlayer(), engines, Watermarker { AudioSealPack.model(paths, OrtSessionFactory()) }, paths, ThermalGuard({ ThermalGuard.NONE }))
    private val tmp = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir

    private fun ref(name: String, lang: Lang): ReferenceClip {
        val f = File(tmp, "spk_$name.wav")
        Wav.write(f, Resampler.resample(Wav.read(File(root, "test/$name.wav")).samples, 16000, 24000), 24000)
        val text = File(root, "test/$name.txt").readText().trim()
        return ReferenceClip(lang, f.absolutePath, if (lang == Lang.EN) text.lowercase() else text)
    }

    private fun voice() = VoiceProfile("t", "Test", mapOf(Lang.EN to ref("en", Lang.EN), Lang.HI to ref("hi", Lang.HI)), 1L, true)

    @Test
    fun speaksBothLanguages_switchingEngines() = runBlocking {
        assumeTrue(synth.missingPacks(Lang.EN).isEmpty() && synth.missingPacks(Lang.HI).isEmpty())
        val v = voice()
        val en = synth.speak(v, listOf(Utterance(Lang.EN, "Hello there. Good night.", 2)), { SynthParams(4) }).toList()
        assertEquals(listOf(SpeakEvent.Sentence(0, 2), SpeakEvent.Sentence(1, 2), SpeakEvent.Done), en)
        assertEquals("zipvoice-en", host.loadedId)
        val hi = synth.speak(v, listOf(Utterance(Lang.HI, "नमस्ते।", 1)), { SynthParams(4) }).toList()
        assertEquals(listOf(SpeakEvent.Sentence(0, 1), SpeakEvent.Done), hi)
        assertEquals("dhvaani-hi", host.loadedId)
        synth.release()
        assertEquals(null, host.loadedId)
    }

    @Test
    fun cancel_midSpeech_stopsWithinAStep() = runBlocking {
        assumeTrue(synth.missingPacks(Lang.EN).isEmpty())
        val v = voice()
        val job = launch(Dispatchers.Default) {
            synth.speak(v, listOf(Utterance(Lang.EN, "This is a long sentence that keeps going for quite a while. And another one.", 2)), { SynthParams(16) }).toList()
        }
        delay(3000)
        val t0 = System.nanoTime()
        job.cancelAndJoin()
        val ms = (System.nanoTime() - t0) / 1_000_000
        assertTrue("cancel took $ms ms", ms < 1500)
        synth.release()
    }

    @Test
    fun mixedText_switchesEnginesInOrder() = runBlocking {
        assumeTrue(synth.missingPacks(Lang.EN).isEmpty() && synth.missingPacks(Lang.HI).isEmpty())
        val plan = TextPlanner().plan("नमस्ते। Good morning. मैं ठीक हूँ।")
        assertEquals(listOf(Lang.HI, Lang.EN, Lang.HI), plan.map { it.lang })
        val events = synth.speak(voice(), plan, { SynthParams(4) }).toList()
        assertEquals((0 until 3).map { SpeakEvent.Sentence(it, 3) } + SpeakEvent.Done, events)
        assertEquals("dhvaani-hi", host.loadedId)
        synth.release()
    }

    @Test
    fun output_isWatermarked() = runBlocking {
        assumeTrue(synth.missingPacks(Lang.EN).isEmpty())
        synth.speak(voice(), listOf(Utterance(Lang.EN, "Good morning. This clip is watermarked.", 2)), { SynthParams(4) }).toList()
        val out = checkNotNull(synth.lastOutput())
        assertEquals(24000, out.sampleRate)
        val r = WatermarkDetector { AudioSealPack.model(paths, OrtSessionFactory()) }.detect(out.samples, out.sampleRate)
        android.util.Log.i("WatermarkRT", "pipeline p=${r.probability} msg=0x${r.message.toString(16)} n=${out.samples.size}")
        assertTrue("p=${r.probability}", r.probability > 0.9f)
        assertEquals(AppId.VALUE, r.message)
        synth.release()
    }

    @Test
    fun highQualityHindi_usesIndicF5_andIsWatermarked() = runBlocking {
        assumeTrue(synth.missingPacks(Lang.HI, highQuality = true).isEmpty())
        val events = synth.speak(voice(), listOf(Utterance(Lang.HI, "नमस्ते।", 1)), { SynthParams(4) }, highQuality = true).toList()
        assertEquals(listOf(SpeakEvent.Sentence(0, 1), SpeakEvent.Done), events)
        assertEquals("indicf5-hi", host.loadedId)
        val out = checkNotNull(synth.lastOutput())
        val r = WatermarkDetector { AudioSealPack.model(paths, OrtSessionFactory()) }.detect(out.samples, out.sampleRate)
        android.util.Log.i("WatermarkRT", "indicf5 pipeline p=${r.probability} msg=0x${r.message.toString(16)} n=${out.samples.size}")
        assertTrue("p=${r.probability}", r.probability > 0.9f)
        assertEquals(AppId.VALUE, r.message)
        synth.release()
    }

    @Test
    fun prepare_loadsTheEngine_soTheFirstSentenceStartsSooner() = runBlocking {
        assumeTrue(synth.missingPacks(Lang.EN).isEmpty())
        val v = voice()
        suspend fun firstSentenceMs(): Long {
            val t0 = System.nanoTime()
            synth.speak(v, listOf(Utterance(Lang.EN, "Hello there.", 1)), { SynthParams(4) }).first { it is SpeakEvent.Sentence }
            return (System.nanoTime() - t0) / 1_000_000
        }
        synth.release()
        val cold = firstSentenceMs()
        synth.release()
        synth.prepare(Lang.EN)
        assertEquals("zipvoice-en", host.loadedId)
        val warm = firstSentenceMs()
        android.util.Log.i("VoiceTwinBench", "first sentence cold=${cold}ms warm=${warm}ms")
        assertTrue("warm $warm ms should beat cold $cold ms", warm < cold)
        synth.release()
    }
}

