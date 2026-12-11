package com.voicetwin.asr

import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import com.voicetwin.engine.api.SpeechDetector
import java.io.Closeable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Silero VAD via sherpa-onnx; speech ranges in 16 kHz samples. */
class SileroSpeechDetector internal constructor(private val modelPath: String) : SpeechDetector, Closeable {
    private val guard = NativeGuard()
    private var vad: Vad? = null

    override suspend fun segments(samples16k: FloatArray): List<IntRange> = guard.use(::releaseNative) {
        withContext(Dispatchers.Default) {
            val v = vad ?: Vad(
                null,
                VadModelConfig(
                    sileroVadModelConfig = SileroVadModelConfig(
                        model = modelPath,
                        threshold = 0.5f,
                        minSilenceDuration = 0.25f,
                        minSpeechDuration = 0.25f,
                        windowSize = WINDOW,
                        maxSpeechDuration = 20f,
                    ),
                    sampleRate = 16000,
                    numThreads = 1,
                ),
            ).also { vad = it }
            v.reset()
            val out = ArrayList<IntRange>()
            fun drain() {
                while (!v.empty()) {
                    val s = v.front()
                    val start = s.start.toInt()
                    out += start until start + s.samples.size
                    v.pop()
                }
            }
            var i = 0
            while (i < samples16k.size) {
                val end = minOf(i + WINDOW, samples16k.size)
                v.acceptWaveform(samples16k.copyOfRange(i, end))
                drain()
                i = end
            }
            v.flush()
            drain()
            out
        }
    }

    override fun close() = guard.close(::releaseNative)

    private fun releaseNative() {
        vad?.release()
        vad = null
    }

    private companion object { const val WINDOW = 512 }
}
