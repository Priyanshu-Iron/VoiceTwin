package com.voicetwin.nativelib

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import java.io.File
import java.nio.FloatBuffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CoexistenceTest {
    private fun asset(name: String): String {
        val ctx = InstrumentationRegistry.getInstrumentation()
        val out = File(ctx.targetContext.cacheDir, name)
        ctx.context.assets.open(name).use { input -> out.outputStream().use { input.copyTo(it) } }
        return out.absolutePath
    }

    @Test
    fun sherpaAndOrt_loadInSameProcess() {
        // sherpa-onnx (static ORT inside libsherpa-onnx-jni.so)
        val vad = Vad(config = VadModelConfig(
            sileroVadModelConfig = SileroVadModelConfig(model = asset("silero_vad.onnx")),
            sampleRate = 16000,
        ))
        vad.acceptWaveform(FloatArray(16000))
        assertFalse(vad.isSpeechDetected())
        vad.release()

        // onnxruntime-android (libonnxruntime.so) in the same process
        val handle = OrtSessionFactory().create(asset("identity.onnx"))
        val env = OrtEnvironment.getEnvironment()
        val input = floatArrayOf(1f, 2f, 3f)
        OnnxTensor.createTensor(env, FloatBuffer.wrap(input), longArrayOf(3)).use { t ->
            handle.session.run(mapOf("x" to t)).use { r ->
                @Suppress("UNCHECKED_CAST")
                val y = (r[0].value as FloatArray)
                assertArrayEquals(input, y, 0f)
            }
        }
        handle.session.close()
    }
}
