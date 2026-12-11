package com.voicetwin.createvoice

import com.voicetwin.audio.Preprocess
import com.voicetwin.audio.PromptCrop
import com.voicetwin.audio.QualityGate
import com.voicetwin.audio.Resampler
import com.voicetwin.engine.api.Lang
import com.voicetwin.engine.api.SpeakerEmbedder
import com.voicetwin.engine.api.SpeechDetector
import com.voicetwin.engine.api.Transcriber
import com.voicetwin.safety.ConsentMatcher
import com.voicetwin.safety.SpeakerCheck
import com.voicetwin.voices.NewTake
import javax.inject.Provider
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

enum class RejectReason { NO_SPEECH, CLIPPING, TOO_QUIET, TOO_NOISY, TOO_SHORT, CONSENT_MISMATCH, SPEAKER_MISMATCH }

sealed interface TakeOutcome {
    /** [promptOptions]: 3–6 s cuts of [NewTake.ref24k] to choose the engine prompt from; the first is the take's. */
    class Accepted(val take: NewTake, val embedding: FloatArray, val promptOptions: List<IntRange> = listOfNotNull(take.promptRange24k)) : TakeOutcome
    data class Rejected(
        val reasons: List<RejectReason>,
        val transcript: String? = null,
        val consentCer: Float? = null,
        val speakerSim: Float? = null,
    ) : TakeOutcome
}

fun interface TakeProcessing {
    /** [prompts]: the everyday sentences shown after the consent sentence (see [ScriptText]). */
    suspend fun process(raw48k: FloatArray, lang: Lang, consentSentence: String, firstEmbedding: FloatArray?, prompts: List<String>): TakeOutcome

    /** What is said in [range] of a take's [ref24k] (when the user picks another prompt cut); null if unknown. */
    suspend fun transcribePrompt(ref24k: FloatArray, range: IntRange, lang: Lang): String? = null

    /** Speaker embedding of 24 kHz speech, comparable with [TakeOutcome.Accepted.embedding]; null if unavailable. */
    suspend fun embed24k(x24k: FloatArray): FloatArray? = null
}

/**
 * One recorded take → gates → VAD trim → 24 kHz normalised reference → ASR → consent check →
 * speaker check against the first take (design §8.3) → engine prompt slice. Stops at the first
 * stage that rejects.
 */
class TakeProcessor(
    private val detector: Provider<SpeechDetector>,
    private val transcriber: Provider<Transcriber>,
    private val embedder: Provider<SpeakerEmbedder>,
    private val compute: CoroutineDispatcher,
) : TakeProcessing {
    override suspend fun process(raw48k: FloatArray, lang: Lang, consentSentence: String, firstEmbedding: FloatArray?, prompts: List<String>): TakeOutcome =
        withContext(compute) {
            val x16 = Resampler.resample(raw48k, 48000, 16000)
            val segs = detector.get().segments(x16)
            val report = QualityGate.check(raw48k, x16, segs)
            if (!report.ok) return@withContext TakeOutcome.Rejected(report.issues.map { RejectReason.valueOf(it.name) })

            val span = Preprocess.speechSpan(segs, x16.size)
            val trimmed16 = x16.copyOfRange(span.first, span.last + 1)
            val from48 = span.first * 3
            val to48 = minOf(raw48k.size, (span.last + 1) * 3)
            val ref24k = Preprocess.normalizeRms(Resampler.resample(raw48k.copyOfRange(from48, to48), 48000, 24000))

            val transcript = transcriber.get().transcribe(trimmed16, 16000, lang).text
            val consent = ConsentMatcher.match(consentSentence, transcript)
            if (!consent.passed) {
                return@withContext TakeOutcome.Rejected(listOf(RejectReason.CONSENT_MISMATCH), transcript, consent.cer)
            }

            val emb = embedder.get().embed(trimmed16)
            val sim = firstEmbedding?.let { SpeakerCheck.cosine(it, emb) }
            if (sim != null && sim < SpeakerCheck.MIN_SIM) {
                return@withContext TakeOutcome.Rejected(listOf(RejectReason.SPEAKER_MISMATCH), transcript, consent.cer, sim)
            }
            // Engine prompt: a 3–6 s slice (P0 finding), cut at a pause or the quietest moment, mapped to ref24k indices.
            // The first cut is the default; the others are offered on the review screen.
            val cuts16 = PromptCrop.candidates(segs, x16)
            val options = cuts16.map { c ->
                val a = ((c.first - span.first) * 3 / 2).coerceIn(0, ref24k.size - 1)
                val b = (((c.last + 1 - span.first) * 3 / 2).coerceAtMost(ref24k.size)) - 1
                a..b
            }.filterIndexed { i, r -> i == 0 || r.last - r.first >= 24000 * 2 } // later cuts must keep 2 s inside the trimmed take
            val promptRange = options.firstOrNull()
            val promptAsr = cuts16.firstOrNull()?.takeIf { promptRange != null }?.let { c -> transcriber.get().transcribe(x16.copyOfRange(c.first, c.last + 1), 16000, lang).text }
            TakeOutcome.Accepted(
                NewTake(
                    lang = lang, ref24k = ref24k, raw48k = raw48k,
                    refText = ScriptText.choose((listOf(consentSentence) + prompts).joinToString(" "), transcript), asrText = transcript,
                    consentSentence = consentSentence, consentCer = consent.cer, speakerSim = sim,
                    snrDb = report.snrDb, speechSec = report.speechSec,
                    promptRange24k = promptRange, promptAsr = promptAsr,
                ),
                emb,
                options,
            )
        }

    override suspend fun embed24k(x24k: FloatArray): FloatArray = withContext(compute) {
        embedder.get().embed(Resampler.resample(x24k, 24000, 16000))
    }

    override suspend fun transcribePrompt(ref24k: FloatArray, range: IntRange, lang: Lang): String = withContext(compute) {
        val slice = ref24k.copyOfRange(range.first.coerceAtLeast(0), (range.last + 1).coerceAtMost(ref24k.size))
        transcriber.get().transcribe(Resampler.resample(slice, 24000, 16000), 16000, lang).text
    }
}
