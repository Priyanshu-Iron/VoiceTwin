package com.voicetwin.createvoice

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
    fun takeProcessor(d: Provider<SpeechDetector>, t: Provider<Transcriber>, e: Provider<SpeakerEmbedder>): TakeProcessor =
        TakeProcessor(d, t, e, Dispatchers.Default)

    @Provides @Singleton
    fun consentPool(): ConsentPool = ConsentPool.load()
}
