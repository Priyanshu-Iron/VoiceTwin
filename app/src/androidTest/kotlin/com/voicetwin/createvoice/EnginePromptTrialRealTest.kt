package com.voicetwin.createvoice

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.voicetwin.asr.AsrFactory
import com.voicetwin.audio.Resampler
import com.voicetwin.audio.Wav
import com.voicetwin.engine.api.EngineHost
import com.voicetwin.engine.api.Lang
import com.voicetwin.engine.api.PackPaths
import com.voicetwin.engine.indicf5.IndicF5Engine
import com.voicetwin.engine.zipvoice.ZipVoiceEngine
import com.voicetwin.engine.zipvoice.ZipVoiceVariant
import com.voicetwin.safety.SpeakerCheck
import com.voicetwin.speak.LiveEngines
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** The test sentence Create Voice speaks from each part of a take, on the real English engine. */
@RunWith(AndroidJUnit4::class)
class EnginePromptTrialRealTest {
    private val root = File("/data/local/tmp/voicetwin")
    private val paths = PackPaths { p, f -> File(root, "$p/$f").takeIf { it.canRead() } }
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun speaksTheTestSentence_inTheVoiceOfThePart_andLeavesNoFileBehind() = runBlocking {
        val engines = LiveEngines(ZipVoiceEngine(ZipVoiceVariant.EN, paths), ZipVoiceEngine(ZipVoiceVariant.HI, paths), IndicF5Engine(paths))
        assumeTrue("packs not pushed", engines.missing(Lang.EN).isEmpty())
        val trial = EnginePromptTrial(EngineHost(engines.factories()), engines, context)
        val ref16 = Wav.read(File(root, "test/en.wav")).samples
        val speech = checkNotNull(trial.speak(Lang.EN, Resampler.resample(ref16, 16000, 24000), File(root, "test/en.txt").readText().trim()))
        trial.release()
        assertTrue("too short: ${speech.size / 24000.0} s", speech.size > 24000 * 3 / 2)
        assertFalse(File(context.cacheDir, "prompt-trial.wav").exists())
        val asr = AsrFactory(paths)
        try {
            val sim = SpeakerCheck.cosine(asr.embedder().embed(ref16), asr.embedder().embed(Resampler.resample(speech, 24000, 16000)))
            assertTrue("voice match $sim", sim >= 0.4f)
        } finally {
            asr.release()
        }
    }
}
