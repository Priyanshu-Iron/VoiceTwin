package com.voicetwin.asr

import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineOmnilingualAsrCtcModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.voicetwin.engine.api.Lang
import com.voicetwin.engine.api.Transcriber
import com.voicetwin.engine.api.Transcript
import java.io.Closeable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Meta Omnilingual ASR 300M (CTC, int8) via sherpa-onnx, one model for Hindi and English.
 * Chosen over Whisper after P2 evaluation on FLEURS Hindi: mean CER 0.07 vs 0.35 (whisper-small
 * int8), no token-limit truncation or hallucination loops. The model needs no language hint; [lang]
 * is only echoed in the result.
 */
class OmniAsrTranscriber internal constructor(private val model: String, private val tokens: String) : Transcriber, Closeable {
    private val guard = NativeGuard()
    private var recognizer: OfflineRecognizer? = null

    override suspend fun transcribe(samples: FloatArray, sr: Int, lang: Lang?): Transcript = guard.use(::releaseNative) {
        require(sr == 16000) { "ASR needs 16 kHz input, got $sr" }
        withContext(Dispatchers.Default) {
            val rec = recognizer ?: OfflineRecognizer(
                null,
                OfflineRecognizerConfig(
                    modelConfig = OfflineModelConfig(
                        omnilingual = OfflineOmnilingualAsrCtcModelConfig(model = model),
                        tokens = tokens,
                        numThreads = 2,
                    ),
                ),
            ).also { recognizer = it }
            val stream = rec.createStream()
            try {
                stream.acceptWaveform(samples, 16000)
                rec.decode(stream)
                Transcript(rec.getResult(stream).text.trim(), lang)
            } finally {
                stream.release()
            }
        }
    }

    override fun close() = guard.close(::releaseNative)

    private fun releaseNative() {
        recognizer?.release()
        recognizer = null
    }
}
