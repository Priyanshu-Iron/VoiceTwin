package com.voicetwin.safety

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import com.voicetwin.nativelib.OrtSessionFactory
import java.nio.FloatBuffer
import java.nio.LongBuffer

/** AudioSeal 16-bit generator + detector on ONNX Runtime (CPU). Sessions open on first use. */
class OrtWatermarkModel(
    private val generatorPath: String,
    private val detectorPath: String,
    private val factory: OrtSessionFactory,
) : WatermarkModel {
    private val env = OrtEnvironment.getEnvironment()
    private val generatorLazy = lazy { factory.create(generatorPath, preferAccel = false).session }
    private val detectorLazy = lazy { factory.create(detectorPath, preferAccel = false).session }
    private val generator by generatorLazy
    private val detector by detectorLazy

    override fun residual(audio16k: FloatArray, message: LongArray): FloatArray {
        val n = audio16k.size.toLong()
        OnnxTensor.createTensor(env, FloatBuffer.wrap(audio16k), longArrayOf(1, 1, n)).use { audio ->
            OnnxTensor.createTensor(env, LongBuffer.wrap(message), longArrayOf(1, message.size.toLong())).use { msg ->
                generator.run(mapOf("audio" to audio, "message" to msg)).use { out ->
                    val buf = (out[0] as OnnxTensor).floatBuffer
                    return FloatArray(audio16k.size) { if (it < buf.limit()) buf.get(it) else 0f }
                }
            }
        }
    }

    override fun detect(audio16k: FloatArray): Pair<FloatArray, Array<FloatArray>> {
        OnnxTensor.createTensor(env, FloatBuffer.wrap(audio16k), longArrayOf(1, 1, audio16k.size.toLong())).use { audio ->
            detector.run(mapOf("audio" to audio)).use { out ->
                val probBuf = (out[0] as OnnxTensor).floatBuffer
                val prob = FloatArray(probBuf.remaining()).also { probBuf.get(it) }
                val bitsBuf = (out[1] as OnnxTensor).floatBuffer
                val t = bitsBuf.remaining() / 16
                val bits = Array(16) { b -> FloatArray(t) { bitsBuf.get(b * t + it) } }
                return prob to bits
            }
        }
    }

    override fun close() {
        if (generatorLazy.isInitialized()) generator.close()
        if (detectorLazy.isInitialized()) detector.close()
    }
}
