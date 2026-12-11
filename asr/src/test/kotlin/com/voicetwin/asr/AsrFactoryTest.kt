package com.voicetwin.asr

import com.voicetwin.engine.api.MissingModelException
import com.voicetwin.engine.api.PackPaths
import com.voicetwin.models.Manifest
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class AsrFactoryTest {
    private val anyFile = File("present")

    private fun factory(installed: Set<String>) = AsrFactory { pack, _ -> if (pack in installed) anyFile else null }

    @Test
    fun factory_missingPack_throwsMissingModel() {
        val f = factory(setOf(ASR_PACK, SPK_PACK))
        val e = assertThrows(MissingModelException::class.java) { f.detector() }
        assertEquals(listOf(VAD_PACK), e.packIds)
        val e2 = assertThrows(MissingModelException::class.java) { factory(setOf(VAD_PACK, SPK_PACK)).transcriber() }
        assertEquals(listOf(ASR_PACK), e2.packIds)
    }

    @Test
    fun missing_listsOnlyUninstalled() {
        assertEquals(listOf(ASR_PACK, SPK_PACK), factory(setOf(VAD_PACK)).missing())
        assertEquals(emptyList<String>(), factory(REQUIRED_PACKS.toSet()).missing())
    }

    @Test
    fun fileNames_matchManifest() {
        val m = Manifest.load()
        for ((pack, files) in PACK_FILES) {
            val listed = m.pack(pack)!!.files.map { it.path }
            assertTrue("$pack: $files not all in $listed", listed.containsAll(files))
        }
    }
}
