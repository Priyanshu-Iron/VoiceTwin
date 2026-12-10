package com.voicetwin.bench

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.voicetwin.asr.AsrFactory
import com.voicetwin.audio.Resampler
import com.voicetwin.audio.Wav
import com.voicetwin.engine.api.EngineHost
import com.voicetwin.engine.api.Lang
import com.voicetwin.engine.api.PackPaths
import com.voicetwin.engine.api.ReferenceClip
import com.voicetwin.engine.indicf5.IndicF5Engine
import com.voicetwin.engine.zipvoice.ZipVoiceEngine
import com.voicetwin.engine.zipvoice.ZipVoiceVariant
import com.voicetwin.speak.LiveEngines
import java.io.File
import javax.inject.Provider
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** The real benchmark env (EngineHost, procfs, WeSpeaker) with pushed models (tools/push_test_models.py). */
@RunWith(AndroidJUnit4::class)
class BenchRealTest {
    private val root = File("/data/local/tmp/voicetwin")
    private val paths = PackPaths { p, f -> File(root, "$p/$f").takeIf { it.canRead() } }
    private val engines = LiveEngines(ZipVoiceEngine(ZipVoiceVariant.EN, paths), ZipVoiceEngine(ZipVoiceVariant.HI, paths), IndicF5Engine(paths))
    private val asr = AsrFactory(paths)
    private val env = AndroidBenchEnv(EngineHost(engines.factories()), engines, Provider { asr.embedder() })
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext

    private fun ref(name: String, lang: Lang): ReferenceClip {
        val f = File(ctx.cacheDir, "bench_$name.wav")
        Wav.write(f, Resampler.resample(Wav.read(File(root, "test/$name.wav")).samples, 16000, 24000), 24000)
        val text = File(root, "test/$name.txt").readText().trim()
        return ReferenceClip(lang, f.absolutePath, if (lang == Lang.EN) text.lowercase() else text)
    }

    @Test
    fun english4Steps_measuresEverything() = runBlocking<Unit> {
        assumeTrue(env.missing("zipvoice-en").isEmpty())
        val rows = BenchRunner(env).run(listOf(BenchCases.defaults().first()), mapOf(Lang.EN to ref("en", Lang.EN))).toList()
        val r = rows.single()
        Log.i(TAG, BenchReport.csv(emptyMap(), rows))
        assertEquals("ok", r.status)
        assertTrue("load ${r.coldLoadMs}", r.coldLoadMs > 0)
        assertTrue(r.firstAudioMs in 1..r.totalMs)
        assertTrue("audio ${r.audioSec}", r.audioSec > 2.0)
        assertTrue("rtf ${r.rtf}", r.rtf > 0.0)
        assertTrue("rss ${r.peakRssMb}", r.peakRssMb > 50.0)
        assertTrue("similarity ${r.similarity}", r.similarity > 0.4)
    }

    @Test
    fun peakRss_readsProcStatus() {
        assertTrue(ProcMemory.peakKb() > 0)
    }

    /**
     * Every default case, printed to logcat as CSV (tag VoiceTwinBench; numbers and device only, no text).
     * Long (IndicF5 16 steps): runs only with -Pandroid.testInstrumentationRunnerArguments.bench=full.
     */
    @Test
    fun fullDefaults_toLogcat() = runBlocking<Unit> {
        assumeTrue(InstrumentationRegistry.getArguments().getString("bench") == "full")
        val refs = mapOf(Lang.EN to ref("en", Lang.EN), Lang.HI to ref("hi", Lang.HI))
        val rows = BenchRunner(env).run(BenchCases.defaults(), refs).toList()
        BenchReport.csv(AndroidDeviceInfo(ctx).describe(), rows).lines().forEach { Log.i(TAG, it) }
        assertTrue(rows.none { it.status == "failed" })
    }

    private companion object {
        const val TAG = "VoiceTwinBench"
    }
}
