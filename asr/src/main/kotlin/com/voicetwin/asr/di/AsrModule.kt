package com.voicetwin.asr.di

import com.voicetwin.asr.AsrFactory
import com.voicetwin.engine.api.PackPaths
import com.voicetwin.engine.api.SpeakerEmbedder
import com.voicetwin.engine.api.SpeechDetector
import com.voicetwin.engine.api.Transcriber
import com.voicetwin.models.ModelRepository
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
object AsrModule {
    @Provides fun packPaths(repo: ModelRepository): PackPaths = PackPaths(repo::pathOf)

    // Unscoped: each get() returns the factory's cached object, or throws MissingModelException.
    @Provides fun detector(f: AsrFactory): SpeechDetector = f.detector()

    @Provides fun transcriber(f: AsrFactory): Transcriber = f.transcriber()

    @Provides fun embedder(f: AsrFactory): SpeakerEmbedder = f.embedder()
}
