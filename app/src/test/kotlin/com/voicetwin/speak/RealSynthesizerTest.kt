package com.voicetwin.speak

import com.voicetwin.audio.StreamPlayer
import com.voicetwin.engine.api.EngineHost
import com.voicetwin.engine.api.Lang
import com.voicetwin.engine.api.PackPaths
import com.voicetwin.engine.indicf5.IndicF5Engine
import com.voicetwin.engine.zipvoice.ZipVoiceEngine
import com.voicetwin.engine.zipvoice.ZipVoiceVariant
import com.voicetwin.safety.AudioSealPack
import com.voicetwin.safety.Watermarker
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RealSynthesizerTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun synth(installed: Set<String>): RealSynthesizer {
        val paths = PackPaths { p, f -> if (p in installed) File(tmp.root, "$p/$f") else null }
        val engines = LiveEngines(ZipVoiceEngine(ZipVoiceVariant.EN, paths), ZipVoiceEngine(ZipVoiceVariant.HI, paths), IndicF5Engine(paths))
        val host = EngineHost(engines.factories())
        return RealSynthesizer(host, StreamPlayer(), engines, Watermarker { error("not used") }, paths, ThermalGuard({ ThermalGuard.NONE }))
    }

    @Test
    fun missingPacks_includesAudioSeal() {
        assertEquals(listOf(AudioSealPack.ID), synth(setOf("zipvoice-en", "vocos-24k")).missingPacks(Lang.EN))
    }

    @Test
    fun allInstalled_nothingMissing() {
        assertTrue(synth(setOf("zipvoice-en", "vocos-24k", AudioSealPack.ID)).missingPacks(Lang.EN).isEmpty())
    }

    @Test
    fun noOutputBeforeSpeaking() {
        assertEquals(null, synth(emptySet()).lastOutput())
    }

    @Test
    fun highQualityHindi_needsIndicF5Packs() {
        val s = synth(setOf("dhvaani-hi", "vocos-24k", AudioSealPack.ID))
        assertTrue(s.missingPacks(Lang.HI).isEmpty())
        assertEquals(listOf("indicf5-hi"), s.missingPacks(Lang.HI, highQuality = true))
        assertTrue(s.missingPacks(Lang.EN, highQuality = true).contains("zipvoice-en"))
    }
}
