package com.voicetwin.engine.zipvoice

import java.io.File

class TtsRequest(
    val text: String,
    val refAudio: FloatArray,
    val refSampleRate: Int,
    val refText: String,
    val numSteps: Int,
    val speed: Float,
    /** DhVaani: `[promptTokens, sentenceTokens]`; null for lexicon-based English. */
    val tokens: Array<Array<String>>?,
)

/** One loaded native TTS model. Not thread-safe: the engine serialises calls. */
interface TtsBackend {
    /** Generates one sentence; returns an empty array when [keepGoing] turned false. */
    fun generate(req: TtsRequest, keepGoing: () -> Boolean): FloatArray
    fun release()
}

fun interface TtsBackendFactory {
    /** [files] maps every `"<pack>/<file>"` of [ZipVoiceVariant.files] to its installed file. */
    fun create(variant: ZipVoiceVariant, files: Map<String, File>): TtsBackend
}
