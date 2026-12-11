package com.voicetwin.bench

import com.voicetwin.engine.api.Lang
import com.voicetwin.engine.api.ReferenceClip
import com.voicetwin.engine.api.SynthParams
import com.voicetwin.engine.api.VoiceCloneEngine
import java.util.Locale
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** One measured configuration: an engine at a step count, speaking [text] in [lang]. */
data class BenchCase(val engineId: String, val lang: Lang, val steps: Int, val text: String)

/** status is ok, skipped or failed; [note] says why (never contains the spoken text). */
data class BenchResult(
    val case: BenchCase,
    val status: String,
    val note: String = "",
    val coldLoadMs: Long = 0,
    val firstAudioMs: Long = 0,
    val totalMs: Long = 0,
    val audioSec: Double = 0.0,
    val rtf: Double = 0.0,
    val peakRssMb: Double = 0.0,
    val rssReset: Boolean = false,
    val similarity: Double = Double.NaN,
)

/** What the runner needs from the platform: engines, a clock, the memory high-water mark, and a speaker judge. */
interface BenchEnv {
    /** Packs [engineId] still needs; empty when it can run. */
    fun missing(engineId: String): List<String>

    /** Unloads whatever is loaded, then loads [engineId] (the timed cold load). */
    suspend fun acquireCold(engineId: String): VoiceCloneEngine

    /** Unloads the engine again after a case. */
    fun release()
    fun nowNanos(): Long

    /** Resets the peak-RSS high-water mark; false if the platform refuses. */
    fun resetPeakRss(): Boolean
    fun peakRssKb(): Long

    /** Speaker similarity (cosine) between the reference and the output. */
    suspend fun similarity(ref: ReferenceClip, out: FloatArray, outRate: Int): Double
}

class BenchRunner(private val env: BenchEnv) {
    /** Runs [cases] in order, emitting one row each; cancelling stops after the running case's current chunk. */
    fun run(cases: List<BenchCase>, refs: Map<Lang, ReferenceClip>): Flow<BenchResult> = flow {
        for (case in cases) emit(runOne(case, refs[case.lang]))
    }

    private suspend fun runOne(case: BenchCase, ref: ReferenceClip?): BenchResult {
        if (ref == null) return BenchResult(case, "skipped", "voice has no ${case.lang.name} recording")
        val missing = env.missing(case.engineId)
        if (missing.isNotEmpty()) return BenchResult(case, "skipped", "missing packs: ${missing.joinToString(" ")}")
        return try {
            val reset = env.resetPeakRss()
            val t0 = env.nowNanos()
            val engine = env.acquireCold(case.engineId)
            val loadNs = env.nowNanos() - t0
            val chunks = mutableListOf<FloatArray>()
            val t1 = env.nowNanos()
            var firstNs = -1L
            engine.synthesize(case.text, ref, SynthParams(case.steps)).collect {
                if (firstNs < 0) firstNs = env.nowNanos() - t1
                chunks += it
            }
            val totalNs = env.nowNanos() - t1
            val rss = env.peakRssKb() / 1024.0
            val out = FloatArray(chunks.sumOf { it.size }).also { a ->
                var at = 0
                for (c in chunks) { c.copyInto(a, at); at += c.size }
            }
            val audioSec = out.size.toDouble() / engine.sampleRate
            BenchResult(
                case, "ok",
                coldLoadMs = loadNs / 1_000_000,
                firstAudioMs = maxOf(firstNs, 0) / 1_000_000,
                totalMs = totalNs / 1_000_000,
                audioSec = audioSec,
                rtf = if (audioSec > 0) totalNs / 1e9 / audioSec else 0.0,
                peakRssMb = rss,
                rssReset = reset,
                similarity = if (out.isEmpty()) Double.NaN else env.similarity(ref, out, engine.sampleRate),
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            BenchResult(case, "failed", e.javaClass.simpleName)
        } finally {
            env.release()
        }
    }
}

object BenchCases {
    const val EN_TEXT = "The quick brown fox jumps over the lazy dog. It was a sunny day."
    const val HI_TEXT = "आज मौसम बहुत अच्छा है। मेरी ट्रेन सात बजकर तीस मिनट पर निकलेगी।"

    /** EN ZipVoice 4/8, HI DhVaani 8/16, HI IndicF5 8/16 (spec §1, §12). */
    fun defaults(): List<BenchCase> = listOf(
        BenchCase("zipvoice-en", Lang.EN, 4, EN_TEXT),
        BenchCase("zipvoice-en", Lang.EN, 8, EN_TEXT),
        BenchCase("dhvaani-hi", Lang.HI, 8, HI_TEXT),
        BenchCase("dhvaani-hi", Lang.HI, 16, HI_TEXT),
        BenchCase("indicf5-hi", Lang.HI, 8, HI_TEXT),
        BenchCase("indicf5-hi", Lang.HI, 16, HI_TEXT),
    )
}

@Serializable
data class BenchRow(
    val engineId: String,
    val lang: String,
    val steps: Int,
    val status: String,
    val note: String,
    val coldLoadMs: Long,
    val firstAudioMs: Long,
    val totalMs: Long,
    val audioSec: Double,
    val rtf: Double,
    val peakRssMb: Double,
    val rssReset: Boolean,
    val similarity: Double?,
)

@Serializable
data class BenchFile(val device: Map<String, String>, val rows: List<BenchRow>)

/** CSV and JSON exports of a run, with the device described up front. */
object BenchReport {
    const val HEADER = "engine,lang,steps,status,note,cold_load_ms,first_audio_ms,total_ms,audio_s,rtf,peak_rss_mb,rss_reset,similarity"
    private val json = Json { prettyPrint = true }

    fun csv(device: Map<String, String>, rows: List<BenchResult>): String = buildString {
        for ((k, v) in device) append("# ").append(k).append('=').append(field(v)).append('\n')
        append(HEADER).append('\n')
        for (r in rows) {
            append(listOf(
                field(r.case.engineId), r.case.lang.name, r.case.steps, r.status, field(r.note),
                r.coldLoadMs, r.firstAudioMs, r.totalMs, f(r.audioSec, 3), f(r.rtf, 3), f(r.peakRssMb, 1), r.rssReset,
                if (r.similarity.isNaN()) "" else f(r.similarity, 3),
            ).joinToString(","))
            append('\n')
        }
    }

    fun json(device: Map<String, String>, rows: List<BenchResult>): String =
        json.encodeToString(BenchFile(device, rows.map { it.toRow() }))

    fun parse(text: String): BenchFile = json.decodeFromString(text)

    private fun BenchResult.toRow() = BenchRow(
        case.engineId, case.lang.name, case.steps, status, note, coldLoadMs, firstAudioMs, totalMs, audioSec, rtf,
        peakRssMb, rssReset, similarity.takeUnless { it.isNaN() },
    )

    private fun f(x: Double, digits: Int) = String.format(Locale.ROOT, "%.${digits}f", x)

    private fun field(s: String) = if (s.any { it == ',' || it == '"' || it == '\n' }) "\"" + s.replace("\"", "\"\"") + "\"" else s
}
