package com.voicetwin.asr

import com.k2fsa.sherpa.onnx.SpeakerEmbeddingExtractor
import com.k2fsa.sherpa.onnx.SpeakerEmbeddingExtractorConfig
import com.voicetwin.engine.api.SpeakerEmbedder
import java.io.Closeable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** WeSpeaker ResNet34 embeddings via sherpa-onnx. */
class SherpaSpeakerEmbedder internal constructor(private val modelPath: String) : SpeakerEmbedder, Closeable {
    private val mutex = Mutex()
    private var extractor: SpeakerEmbeddingExtractor? = null

    val dim: Int get() = extractor?.dim() ?: -1

    override suspend fun embed(samples16k: FloatArray): FloatArray = mutex.withLock {
        withContext(Dispatchers.Default) {
            val ex = extractor ?: SpeakerEmbeddingExtractor(null, SpeakerEmbeddingExtractorConfig(model = modelPath, numThreads = 2))
                .also { extractor = it }
            val stream = ex.createStream()
            try {
                stream.acceptWaveform(samples16k, 16000)
                stream.inputFinished()
                check(ex.isReady(stream)) { "clip too short for a speaker embedding" }
                ex.compute(stream)
            } finally {
                stream.release()
            }
        }
    }

    override fun close() {
        extractor?.release()
        extractor = null
    }
}
