package com.voicetwin.engine.indicf5

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import com.voicetwin.audio.Istft
import com.voicetwin.nativelib.OrtSessionFactory
import java.nio.FloatBuffer
import java.nio.LongBuffer

/**
 * IndicF5 graphs on ONNX Runtime, CPU provider (the step graph is int8 MatMulInteger, which NNAPI does
 * not take): `indicf5_mel.onnx`, `indicf5_step_int8.onnx`, and the shared `vocos_24khz.onnx` whose
 * `mag`/`cos`/`sin` output goes through [Istft].
 */
class OrtIndicF5Backend(files: IndicF5Files, factory: OrtSessionFactory = OrtSessionFactory()) : IndicF5Backend {
    private val env = OrtEnvironment.getEnvironment()
    private val melSession: OrtSession
    private val stepSession: OrtSession
    private val vocosSession: OrtSession

    init {
        // If a later graph fails to open (e.g. out of memory on the 364 MB step graph), close the earlier ones.
        val opened = mutableListOf<OrtSession>()
        try {
            for (f in listOf(files.mel, files.step, files.vocos)) opened += factory.create(f.path, preferAccel = false).session
        } catch (e: Throwable) {
            opened.forEach { runCatching { it.close() } }
            throw e
        }
        melSession = opened[0]
        stepSession = opened[1]
        vocosSession = opened[2]
    }

    override fun mel(audio24k: FloatArray): FloatArray =
        OnnxTensor.createTensor(env, FloatBuffer.wrap(audio24k), longArrayOf(1, audio24k.size.toLong())).use { a ->
            melSession.run(mapOf("audio" to a)).use { out -> floats(out[0] as OnnxTensor) }
        }

    override fun velocity(x: FloatArray, cond: FloatArray, text: LongArray, frames: Int, t: Float): FloatArray {
        val shape = longArrayOf(1, frames.toLong(), 100)
        OnnxTensor.createTensor(env, FloatBuffer.wrap(x), shape).use { xt ->
            OnnxTensor.createTensor(env, FloatBuffer.wrap(cond), shape).use { ct ->
                OnnxTensor.createTensor(env, LongBuffer.wrap(text), longArrayOf(1, frames.toLong())).use { tt ->
                    OnnxTensor.createTensor(env, FloatBuffer.wrap(floatArrayOf(t)), longArrayOf(1)).use { time ->
                        stepSession.run(mapOf("x" to xt, "cond" to ct, "text" to tt, "t" to time)).use { out ->
                            return floats(out[0] as OnnxTensor)
                        }
                    }
                }
            }
        }
    }

    override fun vocode(mel: FloatArray, frames: Int): FloatArray {
        // (frames × 100) row-major -> (1, 100, frames)
        val m = FloatArray(mel.size)
        for (f in 0 until frames) for (c in 0 until 100) m[c * frames + f] = mel[f * 100 + c]
        OnnxTensor.createTensor(env, FloatBuffer.wrap(m), longArrayOf(1, 100, frames.toLong())).use { mt ->
            vocosSession.run(mapOf("mels" to mt)).use { out ->
                val mag = floats(out[0] as OnnxTensor)
                val cos = floats(out[1] as OnnxTensor)
                val sin = floats(out[2] as OnnxTensor)
                return Istft.vocos(mag, cos, sin, frames)
            }
        }
    }

    override fun release() {
        melSession.close()
        stepSession.close()
        vocosSession.close()
    }

    private fun floats(t: OnnxTensor): FloatArray {
        val b = t.floatBuffer
        return FloatArray(b.remaining()).also { b.get(it) }
    }
}
