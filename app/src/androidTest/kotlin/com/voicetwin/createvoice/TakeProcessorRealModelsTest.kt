package com.voicetwin.createvoice

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.voicetwin.asr.AsrFactory
import com.voicetwin.audio.Resampler
import com.voicetwin.audio.Wav
import com.voicetwin.engine.api.Lang
import java.io.File
import javax.inject.Provider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Real VAD + ASR + speaker models (pushed by tools/push_test_models.py) through the take pipeline. */
@RunWith(AndroidJUnit4::class)
class TakeProcessorRealModelsTest {
    private val root = File("/data/local/tmp/voicetwin")
    private val factory = AsrFactory { pack, file -> File(root, "$pack/$file").takeIf { it.canRead() } }
    private val processor = TakeProcessor(Provider { factory.detector() }, Provider { factory.transcriber() },
        Provider { factory.embedder() }, Dispatchers.Default)

    @After fun tearDown() = factory.release()

    private fun take48(name: String): FloatArray = Wav.read(File(root, "test/$name")).let { Resampler.resample(it.samples, it.sampleRate, 48000) }

    @Test
    fun hindiTake_accepted_thenDifferentSpeakerEnglishTake_rejected() = runBlocking {
        assumeTrue(File(root, "test/hi.wav").canRead())
        val hiText = File(root, "test/hi.txt").readText().trim()
        val hi = processor.process(take48("hi.wav"), Lang.HI, hiText, null, emptyList())
        assertTrue("hi take: $hi", hi is TakeOutcome.Accepted)
        hi as TakeOutcome.Accepted
        assertTrue("cer ${hi.take.consentCer}", hi.take.consentCer < 0.25f)

        val enText = File(root, "test/en.txt").readText().trim()
        val en = processor.process(take48("en.wav"), Lang.EN, enText, hi.embedding, emptyList())
        assertTrue("en take: $en", en is TakeOutcome.Rejected)
        assertEquals(listOf(RejectReason.SPEAKER_MISMATCH), (en as TakeOutcome.Rejected).reasons)
    }
}
