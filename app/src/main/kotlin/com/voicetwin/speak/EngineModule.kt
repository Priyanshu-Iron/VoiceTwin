package com.voicetwin.speak

import com.voicetwin.engine.api.EngineHost
import com.voicetwin.engine.api.PackPaths
import com.voicetwin.engine.zipvoice.ZipVoiceEngine
import com.voicetwin.engine.zipvoice.ZipVoiceVariant
import com.voicetwin.text.TextPlanner
import com.voicetwin.voices.VoiceRepository
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object EngineModule {
    @Provides @Singleton
    fun liveEngines(paths: PackPaths): LiveEngines =
        LiveEngines(en = ZipVoiceEngine(ZipVoiceVariant.EN, paths), hi = ZipVoiceEngine(ZipVoiceVariant.HI, paths))

    @Provides @Singleton
    fun engineHost(e: LiveEngines): EngineHost = EngineHost(mapOf(e.en.id to { e.en }, e.hi.id to { e.hi }))

    @Provides
    fun synthesizer(s: RealSynthesizer): Synthesizer = s

    @Provides @Singleton
    fun textPlanner(): TextPlanner = TextPlanner()

    @Provides
    fun voiceSource(repo: VoiceRepository): VoiceSource = VoiceSource { repo.voices }
}
