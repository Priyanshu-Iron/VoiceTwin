package com.voicetwin.asr

import com.voicetwin.engine.api.SpeakerEmbedder
import com.voicetwin.engine.api.SpeechDetector
import com.voicetwin.engine.api.Transcriber
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

const val VAD_PACK = "silero-vad"
const val ASR_PACK = "asr-omni"
const val SPK_PACK = "spk-wespeaker"
val REQUIRED_PACKS = listOf(VAD_PACK, ASR_PACK, SPK_PACK)

internal const val VAD_FILE = "silero_vad.onnx"
internal const val SPK_FILE = "wespeaker_en_voxceleb_resnet34_LM.onnx"

private const val OMNI_DIR = "sherpa-onnx-omnilingual-asr-1600-languages-300M-ctc-v2-int8-2026-02-05"
internal const val ASR_MODEL = "$OMNI_DIR/model.int8.onnx"
internal const val ASR_TOKENS = "$OMNI_DIR/tokens.txt"

internal val PACK_FILES: Map<String, List<String>> = mapOf(
    VAD_PACK to listOf(VAD_FILE),
    ASR_PACK to listOf(ASR_MODEL, ASR_TOKENS),
    SPK_PACK to listOf(SPK_FILE),
)

/** Resolves a file of an installed pack, or null if the pack is missing or damaged. */
fun interface PackPaths {
    fun pathOf(packId: String, file: String): File?
}

class MissingModelException(val packIds: List<String>) : Exception("missing model packs: $packIds")

/**
 * Creates and caches the sherpa-onnx speech objects. Native models load lazily on first use, so
 * asking for an object only checks that its packs are installed.
 */
@Singleton
class AsrFactory @Inject constructor(private val paths: PackPaths) {
    private var vad: SileroSpeechDetector? = null
    private var asr: OmniAsrTranscriber? = null
    private var spk: SherpaSpeakerEmbedder? = null

    /** Required packs that are not installed (or fail the quick size check). */
    fun missing(): List<String> = REQUIRED_PACKS.filter { pack -> PACK_FILES.getValue(pack).any { paths.pathOf(pack, it) == null } }

    @Synchronized
    fun detector(): SpeechDetector = vad ?: SileroSpeechDetector(resolve(VAD_PACK).getValue(VAD_FILE)).also { vad = it }

    @Synchronized
    fun transcriber(): Transcriber = asr ?: resolve(ASR_PACK).let { f ->
        OmniAsrTranscriber(f.getValue(ASR_MODEL), f.getValue(ASR_TOKENS)).also { asr = it }
    }

    @Synchronized
    fun embedder(): SpeakerEmbedder = spk ?: SherpaSpeakerEmbedder(resolve(SPK_PACK).getValue(SPK_FILE)).also { spk = it }

    /** Frees every native model (called when Create Voice closes). */
    @Synchronized
    fun release() {
        vad?.close(); asr?.close(); spk?.close()
        vad = null; asr = null; spk = null
    }

    private fun resolve(pack: String): Map<String, String> {
        val files = PACK_FILES.getValue(pack).associateWith { paths.pathOf(pack, it)?.absolutePath }
        if (files.values.any { it == null }) throw MissingModelException(listOf(pack))
        return files.mapValues { it.value!! }
    }
}
