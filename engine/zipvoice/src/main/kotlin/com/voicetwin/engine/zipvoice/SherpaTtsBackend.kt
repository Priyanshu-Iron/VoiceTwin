package com.voicetwin.engine.zipvoice

import com.k2fsa.sherpa.onnx.GenerationConfig
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsZipVoiceModelConfig
import com.voicetwin.nativelib.ComputeBudget
import java.io.File

/** sherpa-onnx `OfflineTts` with a ZipVoice model config (design §5). */
class SherpaTtsBackend(variant: ZipVoiceVariant, files: Map<String, File>, numThreads: Int = ComputeBudget.THREADS) : TtsBackend {
    private val tts: OfflineTts

    init {
        fun path(key: String) = files.getValue(key).absolutePath
        val zv = OfflineTtsZipVoiceModelConfig(
            tokens = path(variant.tokens), encoder = path(variant.encoder), decoder = path(variant.decoder),
            vocoder = path(variant.vocoder), dataDir = "", lexicon = (variant.lexicons.map { path(it) } + listOfNotNull(files[UNKNOWN_SOUNDS]?.absolutePath)).joinToString(","),
            featScale = 0.1f, tShift = 0.5f, targetRms = 0.1f, guidanceScale = variant.guidance,
        )
        val model = OfflineTtsModelConfig().apply {
            zipvoice = zv
            this.numThreads = numThreads
        }
        tts = OfflineTts(null, OfflineTtsConfig().apply { this.model = model })
    }

    override fun generate(req: TtsRequest, keepGoing: () -> Boolean): FloatArray {
        val cfg = GenerationConfig().apply {
            referenceAudio = req.refAudio
            referenceSampleRate = req.refSampleRate
            referenceText = req.refText
            numSteps = req.numSteps
            speed = req.speed
            tokens = req.tokens
            // Callback after every flow step (empty samples), so a cancel stops within one step
            // instead of after the whole sentence (measured: 1.2 s vs 9.3 s at 16 steps).
            extra = STEP_PROGRESS
        }
        val audio = tts.generateWithConfigAndCallback(req.text, cfg) { if (keepGoing()) 1 else 0 }
        return if (keepGoing()) audio.samples else FloatArray(0)
    }

    override fun release() = tts.release()

    private companion object {
        val STEP_PROGRESS = mapOf("step_progress" to "1")
    }
}
