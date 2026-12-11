package com.voicetwin.models

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ManifestTest {
    @Test
    fun manifest_parsesBundledResource_andIdsUnique() {
        val m = Manifest.load()
        assertTrue(m.packs.isNotEmpty())
        assertEquals(m.packs.size, m.packs.map { it.id }.toSet().size)
        val hex = Regex("^[0-9a-f]{64}$")
        for (p in m.packs) {
            assertTrue("${p.id} has no files", p.files.isNotEmpty())
            assertTrue("${p.id}: importOnly packs have no downloads", !p.importOnly || p.downloads.isEmpty())
            assertTrue("${p.id}: non-import packs need downloads", p.importOnly || p.downloads.isNotEmpty())
            (p.files.map { it.sha256 } + p.downloads.map { it.sha256 }).forEach {
                assertTrue("${p.id} bad sha256 $it", hex.matches(it))
            }
            p.files.forEach { assertTrue("${p.id} unsafe path ${it.path}", !it.path.contains("..")) }
        }
    }

    @Test
    fun indicf5Pack_isImportOnlyGatedNonCommercial() {
        val p = Manifest.load().packs.single { it.id == "indicf5-hi" }
        assertTrue(p.importOnly && p.gated && p.nonCommercial)
        assertEquals(setOf("indicf5_mel.onnx", "indicf5_step_int8.onnx", "vocab.txt"), p.files.map { it.path }.toSet())
    }
}
