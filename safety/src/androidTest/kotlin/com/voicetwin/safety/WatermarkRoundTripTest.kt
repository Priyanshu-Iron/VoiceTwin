package com.voicetwin.safety

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.voicetwin.audio.Resampler
import com.voicetwin.audio.Wav
import com.voicetwin.nativelib.OrtSessionFactory
import java.io.File
import kotlin.math.log10
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Needs `tools/push_test_models.py --serial <device>` first (audioseal pack + test/en.wav). */
@RunWith(AndroidJUnit4::class)
class WatermarkRoundTripTest {
    companion object {
        private val root = File("/data/local/tmp/voicetwin")
        private val model by lazy {
            OrtWatermarkModel(
                File(root, "audioseal/audioseal-16bit-generator.onnx").path,
                File(root, "audioseal/audioseal-16bit-detector.onnx").path,
                OrtSessionFactory(),
            )
        }
        private val clean24k by lazy { Wav.read(File(root, "test/en.wav")).let { Resampler.resample(it.samples, it.sampleRate, 24_000) } }
        private val watermarked by lazy { Watermarker { model }.apply(clean24k) }

        @JvmStatic @AfterClass
        fun close() = model.close()
    }

    private fun assumeModels() = assumeTrue(File(root, "audioseal/audioseal-16bit-detector.onnx").isFile && File(root, "test/en.wav").isFile)

    private val detector = WatermarkDetector { model }

    @Test
    fun watermarked_detected() {
        assumeModels()
        val r = detector.detect(watermarked, 24_000)
        Log.i("WatermarkRT", "float p=${r.probability} msg=0x${r.message.toString(16)}")
        assertTrue("p=${r.probability}", r.probability > 0.9f)
        assertEquals(AppId.VALUE, r.message)
    }

    @Test
    fun afterPcm16_detected() {
        assumeModels()
        val f = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "wm.wav")
        Wav.write(f, watermarked, 24_000)
        val back = Wav.read(f)
        f.delete()
        val r = detector.detect(back.samples, back.sampleRate)
        Log.i("WatermarkRT", "pcm16 p=${r.probability} msg=0x${r.message.toString(16)}")
        assertTrue("p=${r.probability}", r.probability > 0.9f)
        assertEquals(AppId.VALUE, r.message)
    }

    @Test
    fun clean_notDetected() {
        assumeModels()
        val r = detector.detect(clean24k, 24_000)
        Log.i("WatermarkRT", "clean p=${r.probability}")
        assertTrue("p=${r.probability}", r.probability < 0.5f)
    }

    @Test
    fun residualIsQuiet() {
        assumeModels()
        var sig = 0.0
        var noise = 0.0
        for (i in clean24k.indices) {
            sig += clean24k[i] * clean24k[i]
            val d = watermarked[i] - clean24k[i]
            noise += d * d
        }
        val snr = 10 * log10(sig / (noise + 1e-12))
        Log.i("WatermarkRT", "snr=$snr dB")
        assertTrue("snr=$snr", snr > 20)
    }

    @Test
    fun trimmedStart_detected() {
        assumeModels()
        val trimmed = watermarked.copyOfRange(37, watermarked.size) // e.g. a codec delay or an edit
        val r = detector.detect(trimmed, 24_000)
        Log.i("WatermarkRT", "trimmed p=${r.probability} msg=0x${r.message.toString(16)}")
        assertTrue("p=${r.probability}", r.probability > 0.9f)
        assertEquals(AppId.VALUE, r.message)
    }

    @Test
    fun sentenceChunks_concatenated_detected() {
        assumeModels()
        val w = Watermarker { model }
        val chunks = generateSequence(0) { it + 18_000 }.takeWhile { it < clean24k.size }
            .map { w.apply(clean24k.copyOfRange(it, minOf(clean24k.size, it + 18_000))) }.toList()
        val all = FloatArray(chunks.sumOf { it.size }).also { out -> var at = 0; for (c in chunks) { c.copyInto(out, at); at += c.size } }
        val r = detector.detect(all, 24_000)
        Log.i("WatermarkRT", "chunks p=${r.probability} msg=0x${r.message.toString(16)}")
        assertTrue("p=${r.probability}", r.probability > 0.9f)
        assertEquals(AppId.VALUE, r.message)
    }
}
