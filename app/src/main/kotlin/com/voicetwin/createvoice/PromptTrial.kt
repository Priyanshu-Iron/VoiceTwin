package com.voicetwin.createvoice

import android.content.Context
import com.voicetwin.audio.Wav
import com.voicetwin.engine.api.EngineHost
import com.voicetwin.engine.api.Lang
import com.voicetwin.engine.api.ReferenceClip
import com.voicetwin.engine.api.SynthParams
import com.voicetwin.speak.LiveEngines
import com.voicetwin.speak.StepsPreset
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import kotlinx.coroutines.flow.toList

/**
 * Speaks one test sentence cloned from a part of a take, so Create Voice can keep the part that
 * sounds most like the speaker. A one-time cost when the voice is made; nothing is played or kept.
 */
interface PromptTrial {
    /** Test speech (24 kHz) cloned from [prompt24k], whose words are [promptText]; null if [lang]'s live engine is not installed. */
    suspend fun speak(lang: Lang, prompt24k: FloatArray, promptText: String): FloatArray?

    /** Frees the engine the trials loaded. */
    fun release() {}
}

/** [PromptTrial] on the engines Speak uses (ZipVoice for English, DhVaani for Hindi), at Speak's default steps. */
class EnginePromptTrial @Inject constructor(
    private val host: EngineHost,
    private val engines: LiveEngines,
    @ApplicationContext private val context: Context,
) : PromptTrial {
    override suspend fun speak(lang: Lang, prompt24k: FloatArray, promptText: String): FloatArray? {
        if (engines.missing(lang).isNotEmpty()) return null
        // The engine reads its reference from a file; this one holds the user's voice only while the trial runs.
        val wav = File(context.cacheDir, "prompt-trial.wav")
        try {
            Wav.write(wav, prompt24k, 24000)
            val chunks = host.exclusive {
                host.acquire(engines.forLang(lang).id)
                    .synthesize(SENTENCE.getValue(lang), ReferenceClip(lang, wav.path, promptText), SynthParams(steps(lang)))
                    .toList()
            }
            val out = FloatArray(chunks.sumOf { it.size })
            var at = 0
            for (c in chunks) { c.copyInto(out, at); at += c.size }
            return out
        } finally {
            wav.delete()
        }
    }

    override fun release() = host.trim()

    companion object {
        /** About 3 s each: long enough for a steady voice match, short enough to test three parts. */
        val SENTENCE = mapOf(
            Lang.EN to "Thank you for waiting. I will call you back in a few minutes.",
            Lang.HI to "आज मौसम बहुत सुहाना है, चलो शाम को बाहर घूमने चलते हैं।",
        )

        /** Speak's default steps for [lang] (see SpeakViewModel). */
        fun steps(lang: Lang) = if (lang == Lang.EN) StepsPreset.FAST.steps else StepsPreset.BALANCED.steps
    }
}
