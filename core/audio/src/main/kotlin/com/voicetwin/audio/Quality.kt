package com.voicetwin.audio

import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sqrt

enum class QualityIssue { NO_SPEECH, CLIPPING, TOO_QUIET, TOO_NOISY, TOO_SHORT }

data class QualityReport(
    val issues: List<QualityIssue>,
    val speechSec: Float,
    val speechDbfs: Float,
    val snrDb: Float,
    val clippedFraction: Float,
) {
    val ok: Boolean get() = issues.isEmpty()
}

/** Reference-take gates (design §8.3). `speech` holds 16 kHz sample ranges from the VAD. */
object QualityGate {
    const val SR = 16000
    const val CLIP_LEVEL = 0.999f
    const val MAX_CLIPPED = 0.001f
    const val MIN_SPEECH_DBFS = -35f
    const val MIN_SNR_DB = 15f
    const val MIN_SPEECH_SEC = 3f
    private const val MARGIN = SR / 10 // 100 ms excluded next to speech when measuring noise
    private const val MIN_NOISE = (SR * 0.3).toInt()
    private const val FRAME = SR / 50 // 20 ms

    fun check(raw48k: FloatArray, x16k: FloatArray, speech: List<IntRange>): QualityReport {
        val clipped = if (raw48k.isEmpty()) 0f else raw48k.count { abs(it) >= CLIP_LEVEL }.toFloat() / raw48k.size
        val segs = speech.map { it.first.coerceAtLeast(0)..it.last.coerceAtMost(x16k.size - 1) }.filter { !it.isEmpty() }
        if (segs.isEmpty()) return QualityReport(listOf(QualityIssue.NO_SPEECH), 0f, -120f, 0f, clipped)

        val inSpeech = BooleanArray(x16k.size)
        val nearSpeech = BooleanArray(x16k.size)
        for (s in segs) {
            for (i in s) inSpeech[i] = true
            for (i in (s.first - MARGIN).coerceAtLeast(0)..(s.last + MARGIN).coerceAtMost(x16k.size - 1)) nearSpeech[i] = true
        }
        var speechSum = 0.0
        var speechN = 0
        var noiseSum = 0.0
        var noiseN = 0
        for (i in x16k.indices) {
            val v = x16k[i].toDouble() * x16k[i]
            if (inSpeech[i]) { speechSum += v; speechN++ } else if (!nearSpeech[i]) { noiseSum += v; noiseN++ }
        }
        val speechRms = sqrt(speechSum / speechN)
        val noiseRms = if (noiseN >= MIN_NOISE) sqrt(noiseSum / noiseN) else quietestFramesRms(x16k)
        val speechDbfs = db(speechRms).coerceAtLeast(-120f)
        val snr = db(speechRms / maxOf(noiseRms, 1e-6)).coerceIn(0f, 60f)
        val speechSec = speechN.toFloat() / SR

        val issues = buildList {
            if (clipped > MAX_CLIPPED) add(QualityIssue.CLIPPING)
            if (speechDbfs < MIN_SPEECH_DBFS) add(QualityIssue.TOO_QUIET)
            if (snr < MIN_SNR_DB) add(QualityIssue.TOO_NOISY)
            if (speechSec < MIN_SPEECH_SEC) add(QualityIssue.TOO_SHORT)
        }
        return QualityReport(issues, speechSec, speechDbfs, snr, clipped)
    }

    /** RMS of the quietest 10 % of 20 ms frames (at least one frame). */
    private fun quietestFramesRms(x: FloatArray): Double {
        val frames = (x.size / FRAME).coerceAtLeast(1)
        val energies = DoubleArray(frames) { f ->
            val from = f * FRAME
            val to = minOf(from + FRAME, x.size)
            if (to <= from) 0.0 else (from until to).sumOf { x[it].toDouble() * x[it] } / (to - from)
        }.sorted()
        val k = (frames / 10).coerceAtLeast(1)
        return sqrt(energies.take(k).average())
    }

    private fun db(v: Double): Float = if (v <= 0.0) -120f else (20 * log10(v)).toFloat()
}
