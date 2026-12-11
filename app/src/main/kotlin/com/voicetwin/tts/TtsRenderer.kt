package com.voicetwin.tts

import android.speech.tts.TextToSpeech
import com.voicetwin.audio.Resampler
import com.voicetwin.engine.api.Lang
import com.voicetwin.engine.api.SynthParams
import com.voicetwin.speak.SpeakViewModel
import com.voicetwin.speak.SpeechRenderer
import com.voicetwin.speak.VoiceSource
import com.voicetwin.text.TextPlanner
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.first

/** Where rendered PCM16 goes: the platform SynthesisCallback in the service, a recorder in tests. */
interface TtsSink {
    val maxBufferBytes: Int
    fun start(sampleRate: Int)
    fun audio(bytes: ByteArray, offset: Int, length: Int)
}

/**
 * The system-TTS core: speaks with the user's chosen voice through the same watermarked path as Speak.
 * No active voice, or a deleted one, is an error: nothing is spoken without a consented voice.
 */
class TtsRenderer @Inject constructor(
    private val active: ActiveVoice,
    private val voices: VoiceSource,
    private val renderer: SpeechRenderer,
    private val planner: TextPlanner,
) {
    /** A TextToSpeech.LANG_* status for an ISO 639-2 language and ISO 3166 alpha-3 country. */
    fun languageStatus(language: String?, country: String?): Int {
        val lang = langOf(language) ?: return TextToSpeech.LANG_NOT_SUPPORTED
        if (renderer.missingPacks(lang, false).isNotEmpty()) return TextToSpeech.LANG_MISSING_DATA
        return if (country.orEmpty().uppercase() in COUNTRIES.getValue(lang)) TextToSpeech.LANG_COUNTRY_AVAILABLE else TextToSpeech.LANG_AVAILABLE
    }

    /** Renders [text] into [sink] as 24 kHz mono PCM16; returns TextToSpeech.SUCCESS or an ERROR_* code. */
    suspend fun synthesize(text: String, speechRate: Int, sink: TtsSink): Int {
        val id = active.id ?: return TextToSpeech.ERROR_SERVICE
        val voice = voices.voices().first().firstOrNull { it.id == id } ?: return TextToSpeech.ERROR_SERVICE
        val plan = planner.plan(text)
        val langs = plan.map { it.lang }.distinct()
        if (langs.any { voice.promptFor(it) == null }) return TextToSpeech.ERROR_SERVICE
        if (langs.any { renderer.missingPacks(it, false).isNotEmpty() }) return TextToSpeech.ERROR_NOT_INSTALLED_YET
        val speed = (speechRate / 100f).coerceIn(SpeakViewModel.MIN_SPEED, SpeakViewModel.MAX_SPEED)
        sink.start(RATE)
        if (plan.isEmpty()) return TextToSpeech.SUCCESS
        return try {
            renderer.render(voice, plan) { lang -> SynthParams(if (lang == Lang.EN) EN_STEPS else HI_STEPS, speed) }.collect { pcm ->
                val samples = if (pcm.sampleRate == RATE) pcm.samples else Resampler.resample(pcm.samples, pcm.sampleRate, RATE)
                write(pcm16(samples), sink)
            }
            TextToSpeech.SUCCESS
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            TextToSpeech.ERROR_SYNTHESIS
        }
    }

    private fun write(bytes: ByteArray, sink: TtsSink) {
        val step = (sink.maxBufferBytes / 2 * 2).coerceAtLeast(2)
        var at = 0
        while (at < bytes.size) {
            val n = minOf(step, bytes.size - at)
            sink.audio(bytes, at, n)
            at += n
        }
    }

    companion object {
        const val RATE = 24000
        /** System TTS uses the live engines' defaults; IndicF5 is too slow for a system engine. */
        const val EN_STEPS = 4
        const val HI_STEPS = 8
        private val COUNTRIES = mapOf(Lang.HI to setOf("IND"), Lang.EN to setOf("USA", "IND", "GBR"))

        fun langOf(language: String?): Lang? = when (language?.lowercase()) {
            "hin", "hi" -> Lang.HI
            "eng", "en" -> Lang.EN
            else -> null
        }

        /** Little-endian PCM16, clipped to ±32767. */
        fun pcm16(x: FloatArray): ByteArray {
            val out = ByteArray(x.size * 2)
            for (i in x.indices) {
                val v = (x[i].coerceIn(-1f, 1f) * 32767f).toInt()
                out[2 * i] = (v and 0xFF).toByte()
                out[2 * i + 1] = ((v shr 8) and 0xFF).toByte()
            }
            return out
        }
    }
}
