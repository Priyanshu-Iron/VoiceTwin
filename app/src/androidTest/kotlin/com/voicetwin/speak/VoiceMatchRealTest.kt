package com.voicetwin.speak

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.voicetwin.asr.AsrFactory
import com.voicetwin.audio.Pcm
import com.voicetwin.audio.Resampler
import com.voicetwin.audio.Wav
import com.voicetwin.engine.api.Lang
import com.voicetwin.engine.api.PackPaths
import com.voicetwin.engine.api.ReferenceClip
import com.voicetwin.engine.api.VoiceProfile
import java.io.File
import javax.inject.Provider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** The real WeSpeaker scorer behind "Voice match", with pushed models. */
@RunWith(AndroidJUnit4::class)
class VoiceMatchRealTest {
    private val root = File("/data/local/tmp/voicetwin")
    private val paths = PackPaths { p, f -> File(root, "$p/$f").takeIf { it.canRead() } }
    private val asr = AsrFactory(paths)
    private val match = EmbeddingVoiceMatch(Provider { asr.embedder() })
    private val tmp = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir

    private fun voice(): Pair<VoiceProfile, Pcm> {
        val pcm = Wav.read(File(root, "test/en.wav")).let { Pcm(Resampler.resample(it.samples, it.sampleRate, 24000), 24000) }
        val f = File(tmp, "match_en.wav").also { Wav.write(it, pcm.samples, 24000) }
        return VoiceProfile("t", "Test", mapOf(Lang.EN to ReferenceClip(Lang.EN, f.absolutePath, "x")), 1L, true) to pcm
    }

    @Test
    fun theRecordingItself_matchesAlmostFully_andATinyClipIsNotScored() = runBlocking {
        assumeTrue(paths.pathOf("spk-wespeaker", "wespeaker_en_voxceleb_resnet34_LM.onnx") != null)
        val (v, pcm) = voice()
        val self = match.score(v, Lang.EN, pcm)!!
        assertTrue("self match $self", self > 0.95f)
        assertEquals(self, match.score(v, Lang.EN, pcm)!!, 1e-4f) // cached reference gives the same score
        assertEquals(null, match.score(v, Lang.EN, Pcm(FloatArray(240), 24000)))
        assertEquals(null, match.score(v, Lang.HI, pcm)) // no Hindi recording in this voice
        asr.release()
    }
}
