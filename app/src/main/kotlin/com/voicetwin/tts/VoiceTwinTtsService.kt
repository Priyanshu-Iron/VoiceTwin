package com.voicetwin.tts

import android.media.AudioFormat
import android.speech.tts.SynthesisCallback
import android.speech.tts.SynthesisRequest
import android.speech.tts.TextToSpeech
import android.speech.tts.TextToSpeechService
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking

/**
 * VoiceTwin as an Android TTS engine (Settings → Text-to-speech): speaks with the voice chosen on
 * My voices, watermarked like every other output. Requests are handled one at a time on the
 * framework's synthesis thread; [onStop] cancels the running one between flow steps.
 */
@AndroidEntryPoint
class VoiceTwinTtsService : TextToSpeechService() {
    @Inject lateinit var renderer: TtsRenderer

    @Volatile private var job: Job? = null
    @Volatile private var current = arrayOf("hin", "IND", "")

    override fun onIsLanguageAvailable(lang: String?, country: String?, variant: String?): Int = renderer.languageStatus(lang, country)

    override fun onGetLanguage(): Array<String> = current

    override fun onLoadLanguage(lang: String?, country: String?, variant: String?): Int {
        val status = renderer.languageStatus(lang, country)
        if (status >= TextToSpeech.LANG_AVAILABLE) current = arrayOf(lang.orEmpty(), country.orEmpty(), variant.orEmpty())
        return status
    }

    override fun onStop() {
        job?.cancel()
    }

    override fun onSynthesizeText(request: SynthesisRequest, callback: SynthesisCallback) {
        val sink = object : TtsSink {
            override val maxBufferBytes: Int get() = callback.maxBufferSize
            override fun start(sampleRate: Int) {
                callback.start(sampleRate, AudioFormat.ENCODING_PCM_16BIT, 1)
            }
            override fun audio(bytes: ByteArray, offset: Int, length: Int) {
                callback.audioAvailable(bytes, offset, length)
            }
        }
        val text = request.charSequenceText?.toString() ?: ""
        runBlocking {
            val work = async { renderer.synthesize(text, request.speechRate, sink) }
            job = work
            val code = try {
                work.await()
            } catch (e: CancellationException) {
                TextToSpeech.STOPPED
            } finally {
                job = null
            }
            when (code) {
                TextToSpeech.SUCCESS -> callback.done()
                TextToSpeech.STOPPED -> Unit
                else -> {
                    // The platform reports error() to the app only once the callback has started.
                    if (!callback.hasStarted()) callback.start(TtsRenderer.RATE, AudioFormat.ENCODING_PCM_16BIT, 1)
                    callback.error(code)
                }
            }
        }
    }
}
