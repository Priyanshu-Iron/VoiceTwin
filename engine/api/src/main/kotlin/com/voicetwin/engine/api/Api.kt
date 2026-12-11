package com.voicetwin.engine.api

import kotlinx.coroutines.flow.Flow

enum class Lang { HI, EN }

/** A reference take: 24 kHz mono WAV plus its exact transcript. */
data class ReferenceClip(val lang: Lang, val wavPath: String, val text: String)

data class VoiceProfile(
    val id: String,
    val name: String,
    val refs: Map<Lang, ReferenceClip>,
    val createdAt: Long,
    val consentVerified: Boolean,
    /** Short (3–6 s) engine prompts cut from [refs]; missing for profiles saved before P3. */
    val prompts: Map<Lang, ReferenceClip> = emptyMap(),
) {
    /** What the live engines clone from: the short prompt when there is one, else the whole take. */
    fun promptFor(lang: Lang): ReferenceClip? = prompts[lang] ?: refs[lang]
}

data class SynthParams(val numSteps: Int, val speed: Float = 1f, val guidanceScale: Float? = null) {
    init {
        require(numSteps in 4..32) { "numSteps must be in 4..32, was $numSteps" }
    }
}

interface VoiceCloneEngine {
    val id: String
    val languages: Set<Lang>
    val sampleRate: Int
    suspend fun load()
    fun unload()

    /** One chunk per sentence. Cancelling collection stops native generation. */
    fun synthesize(text: String, ref: ReferenceClip, params: SynthParams): Flow<FloatArray>
}

data class Transcript(val text: String, val lang: Lang?)

interface Transcriber {
    suspend fun transcribe(samples: FloatArray, sr: Int, lang: Lang?): Transcript
}

/** Voice activity detection: speech ranges as 16 kHz sample indices (end exclusive). */
interface SpeechDetector {
    suspend fun segments(samples16k: FloatArray): List<IntRange>
}

/** Speaker embedding of 16 kHz audio, for same-speaker checks. */
interface SpeakerEmbedder {
    suspend fun embed(samples16k: FloatArray): FloatArray
}
