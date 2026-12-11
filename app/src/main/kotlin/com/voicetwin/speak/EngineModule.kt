package com.voicetwin.speak

import com.voicetwin.engine.api.EngineHost
import com.voicetwin.engine.api.PackPaths
import com.voicetwin.engine.indicf5.IndicF5Engine
import com.voicetwin.engine.zipvoice.ZipVoiceEngine
import com.voicetwin.engine.zipvoice.ZipVoiceVariant
import com.voicetwin.nativelib.OrtSessionFactory
import com.voicetwin.safety.AudioSealPack
import com.voicetwin.safety.WatermarkDetector
import com.voicetwin.safety.Watermarker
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
        LiveEngines(
            en = ZipVoiceEngine(ZipVoiceVariant.EN, paths),
            hi = ZipVoiceEngine(ZipVoiceVariant.HI, paths),
            hiHq = IndicF5Engine(paths),
        )

    @Provides @Singleton
    fun engineHost(e: LiveEngines): EngineHost = EngineHost(e.factories())

    @Provides
    fun synthesizer(s: RealSynthesizer): Synthesizer = s

    @Provides
    fun speechRenderer(s: RealSynthesizer): SpeechRenderer = s

    /** AudioSeal generator, opened on the first spoken sentence. */
    @Provides @Singleton
    fun watermarker(paths: PackPaths, f: OrtSessionFactory): Watermarker = Watermarker { AudioSealPack.model(paths, f) }

    /** AudioSeal detector, opened on the first check. */
    @Provides @Singleton
    fun watermarkDetector(paths: PackPaths, f: OrtSessionFactory): WatermarkDetector = WatermarkDetector { AudioSealPack.model(paths, f) }

    @Provides
    fun outputStore(s: MediaStoreOutputStore): OutputStore = s

    @Provides @Singleton
    fun textPlanner(): TextPlanner = TextPlanner()

    @Provides
    fun voiceSource(repo: VoiceRepository): VoiceSource = VoiceSource { repo.voices }

    @Provides @Singleton
    fun thermalGuard(@dagger.hilt.android.qualifiers.ApplicationContext ctx: android.content.Context): ThermalGuard {
        val pm = ctx.getSystemService(android.os.PowerManager::class.java)
        return ThermalGuard({ if (android.os.Build.VERSION.SDK_INT >= 29) pm.currentThermalStatus else ThermalGuard.NONE })
    }

    @Provides
    fun speakClock(): SpeakClock = SpeakClock { android.os.SystemClock.elapsedRealtime() }

    /** Clips live inside each voice's folder (same root as VoicesModule), so they go with the voice. */
    @Provides @Singleton
    fun clipLibrary(@dagger.hilt.android.qualifiers.ApplicationContext ctx: android.content.Context): ClipLibrary =
        FileClipLibrary(java.io.File(ctx.filesDir, "voices"))

    @Provides
    fun voiceMatch(m: EmbeddingVoiceMatch): VoiceMatch = m

    @Provides
    fun clipPlayback(player: com.voicetwin.audio.ClipPlayer): ClipPlayback = ClipPlayback(player::play)
}
