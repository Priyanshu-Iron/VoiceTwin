package com.voicetwin.tts

import androidx.activity.ComponentActivity
import android.content.Intent
import android.os.Bundle
import android.speech.tts.TextToSpeech
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/** Answers the system's CHECK_TTS_DATA: which VoiceTwin languages have their models installed. */
@AndroidEntryPoint
class CheckVoiceDataActivity : ComponentActivity() {
    @Inject lateinit var renderer: TtsRenderer

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val all = listOf("hin" to "IND", "eng" to "USA")
        val (ok, missing) = all.partition { (l, c) -> renderer.languageStatus(l, c) >= TextToSpeech.LANG_AVAILABLE }
        val data = Intent()
            .putStringArrayListExtra(TextToSpeech.Engine.EXTRA_AVAILABLE_VOICES, ArrayList(ok.map { "${it.first}-${it.second}" }))
            .putStringArrayListExtra(TextToSpeech.Engine.EXTRA_UNAVAILABLE_VOICES, ArrayList(missing.map { "${it.first}-${it.second}" }))
        setResult(TextToSpeech.Engine.CHECK_VOICE_DATA_PASS, data)
        finish()
    }
}
