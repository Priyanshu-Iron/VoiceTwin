package com.voicetwin.createvoice

import com.voicetwin.audio.AudioRecorder
import com.voicetwin.audio.TakeRecorder
import com.voicetwin.engine.api.SpeakerEmbedder
import com.voicetwin.engine.api.SpeechDetector
import com.voicetwin.engine.api.Transcriber
import com.voicetwin.safety.ConsentPool
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Provider
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers

@Module
@InstallIn(SingletonComponent::class)
object CreateVoiceModule {
    @Provides
    fun takeProcessor(d: Provider<SpeechDetector>, t: Provider<Transcriber>, e: Provider<SpeakerEmbedder>): TakeProcessing =
        TakeProcessor(d, t, e, Dispatchers.Default)

    @Provides @Singleton
    fun consentPool(): ConsentPool = ConsentPool.load()

    @Provides
    fun recorder(r: AudioRecorder): TakeRecorder = r

    @Provides
    fun env(e: RealCreateVoiceEnv): CreateVoiceEnv = e

    @Provides
    fun promptTrial(t: EnginePromptTrial): PromptTrial = t
}
