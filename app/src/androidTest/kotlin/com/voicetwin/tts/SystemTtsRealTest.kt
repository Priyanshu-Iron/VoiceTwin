package com.voicetwin.tts

import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.system.Os
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.voicetwin.audio.Resampler
import com.voicetwin.audio.Wav
import com.voicetwin.engine.api.Lang
import com.voicetwin.safety.AppId
import com.voicetwin.safety.AudioSealPack
import com.voicetwin.safety.WatermarkDetector
import com.voicetwin.nativelib.OrtSessionFactory
import com.voicetwin.engine.api.PackPaths
import com.voicetwin.voices.NewTake
import com.voicetwin.voices.VoiceDb
import com.voicetwin.voices.VoiceRepository
import java.io.File
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * VoiceTwin through Android's own TextToSpeech API (engine com.voicetwin), with the pushed test
 * models linked into the app's model folder and a test voice saved from the pushed clips.
 */
@RunWith(AndroidJUnit4::class)
class SystemTtsRealTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private val pushed = File("/data/local/tmp/voicetwin")
    private val models = File(ctx.filesDir, "models")
    private val linked = mutableListOf<File>()
    private lateinit var tts: TextToSpeech
    private val active = ActiveVoiceStore(ctx)
    private var voiceId = ""

    private fun link(pack: String, vararg files: String) {
        for (f in files) {
            val dst = File(models, "$pack/$f").apply { parentFile!!.mkdirs(); delete() }
            Os.symlink(File(pushed, "$pack/$f").absolutePath, dst.absolutePath)
            linked += dst
        }
    }

    @Before
    fun setUp() {
        assumeTrue(File(pushed, "zipvoice-en").isDirectory && File(pushed, "audioseal").isDirectory)
        link("zipvoice-en", *listOf("encoder.int8.onnx", "decoder.int8.onnx", "tokens.txt", "lexicon.txt")
            .map { "sherpa-onnx-zipvoice-distill-int8-zh-en-emilia/$it" }.toTypedArray(), "lexicon-en-us.txt")
        link("vocos-24k", "vocos_24khz.onnx")
        link("audioseal", "audioseal-16bit-generator.onnx", "audioseal-16bit-detector.onnx")
        // Saved before the engine binds: the app's VoiceRepository cleans up unknown folders when it is created.
        voiceId = saveVoice()
        val ready = CountDownLatch(1)
        var status = -99
        tts = TextToSpeech(ctx, { s -> status = s; ready.countDown() }, "com.voicetwin")
        assertTrue(ready.await(30, TimeUnit.SECONDS))
        assertEquals(TextToSpeech.SUCCESS, status)
    }

    @After
    fun tearDown() {
        if (::tts.isInitialized) tts.shutdown()
        active.set(null)
        linked.forEach { it.delete() }
        if (voiceId.isNotEmpty()) runBlocking {
            val db = Room.databaseBuilder(ctx, VoiceDb::class.java, "voices.db").build()
            try { VoiceRepository(db, File(ctx.filesDir, "voices")).delete(voiceId) } finally { db.close() }
        }
    }

    /** Saves a voice from the pushed clips (instrumented stand-in for Create Voice). */
    private fun saveVoice(): String = runBlocking {
        val db = Room.databaseBuilder(ctx, VoiceDb::class.java, "voices.db").build()
        try {
            val repo = VoiceRepository(db, File(ctx.filesDir, "voices").apply { mkdirs() })
            fun take(name: String, lang: Lang): NewTake {
                val x16 = Wav.read(File(pushed, "test/$name.wav")).samples
                val text = File(pushed, "test/$name.txt").readText().trim().let { if (lang == Lang.EN) it.lowercase() else it }
                return NewTake(lang, Resampler.resample(x16, 16000, 24000), Resampler.resample(x16, 16000, 48000), text, text, text, 0f, 0.9f, 30f, 5f)
            }
            repo.save("TTS test", listOf(take("hi", Lang.HI), take("en", Lang.EN))).id
        } finally {
            db.close()
        }
    }

    private fun synthesize(text: String, out: File): String? {
        val done = CountDownLatch(1)
        var error: String? = null
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) = Unit
            override fun onDone(id: String?) = done.countDown()
            @Deprecated("API 21") override fun onError(id: String?) { error = "error"; done.countDown() }
            override fun onError(id: String?, code: Int) { error = "error $code"; done.countDown() }
        })
        tts.language = Locale.forLanguageTag("en-US")
        assertEquals(TextToSpeech.SUCCESS, tts.synthesizeToFile(text, Bundle(), out, "u1"))
        assertTrue("timed out", done.await(180, TimeUnit.SECONDS))
        return error
    }

    @Test
    fun languages_reportInstalledPacks() {
        assertEquals(TextToSpeech.LANG_COUNTRY_AVAILABLE, tts.isLanguageAvailable(Locale.forLanguageTag("en-US")))
        assertEquals(TextToSpeech.LANG_NOT_SUPPORTED, tts.isLanguageAvailable(Locale.FRENCH))
    }

    @Test
    fun noActiveVoice_errors() {
        active.set(null)
        val err = synthesize("Hello there.", File(ctx.cacheDir, "tts_none.wav"))
        assertEquals("error ${TextToSpeech.ERROR_SERVICE}", err)
    }

    @Test
    fun activeVoice_synthesizeToFile_isWatermarked() {
        active.set(voiceId)
        val out = File(ctx.cacheDir, "tts_en.wav")
        assertEquals(null, synthesize("Hello there. This is my cloned voice.", out))
        val pcm = Wav.read(out)
        assertEquals(24000, pcm.sampleRate)
        assertTrue("seconds ${pcm.samples.size / 24000.0}", pcm.samples.size > 24000)
        val paths = PackPaths { p, f -> File(pushed, "$p/$f").takeIf { it.canRead() } }
        val r = runBlocking { WatermarkDetector { AudioSealPack.model(paths, OrtSessionFactory()) }.detect(pcm.samples, pcm.sampleRate) }
        assertTrue("p ${r.probability} msg ${r.message}", r.isVoiceTwin)
        assertEquals(AppId.VALUE, r.message)
    }
}
