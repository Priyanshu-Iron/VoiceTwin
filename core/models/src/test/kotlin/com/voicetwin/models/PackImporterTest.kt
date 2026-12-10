package com.voicetwin.models

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class PackImporterTest {
    private lateinit var root: File
    private lateinit var importer: PackImporter
    private val model = "model-bytes".toByteArray()
    private val tokens = "a\t0\n".toByteArray()

    private fun sha(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

    private val gated = PackEntry(
        id = "gated-hi", engine = "hi", title = "Gated", license = "CC-BY-NC-4.0", licenseUrl = "https://x",
        nonCommercial = true, gated = true, importOnly = true, downloads = emptyList(),
        files = listOf(PackFile("m.onnx", sha(model), model.size.toLong()), PackFile("tokens.txt", sha(tokens), tokens.size.toLong())),
    )
    private val public = gated.copy(id = "public-en", importOnly = false, gated = false,
        downloads = listOf(Download("https://x/m", sha(model), model.size.toLong())))

    private fun zip(entries: Map<String, ByteArray>): ByteArray = ByteArrayOutputStream().also { bos ->
        ZipOutputStream(bos).use { z ->
            for ((name, bytes) in entries) { z.putNextEntry(ZipEntry(name)); z.write(bytes); z.closeEntry() }
        }
    }.toByteArray()

    private fun packJson(id: String) = """{"id":"$id","version":1}""".toByteArray()

    @Before
    fun setUp() {
        root = Files.createTempDirectory("imp").toFile()
        importer = PackImporter(Manifest(1, listOf(gated, public)), PackInstaller(File(root, "models")), File(root, "staging"))
    }

    private fun import(bytes: ByteArray) = runBlocking { importer.import { ByteArrayInputStream(bytes) } }

    @Test
    fun import_validPack_installs() {
        val r = import(zip(mapOf("pack.json" to packJson("gated-hi"), "m.onnx" to model, "tokens.txt" to tokens)))
        assertTrue(r is InstallResult.Ok)
        assertArrayEquals(model, File(root, "models/gated-hi/m.onnx").readBytes())
        assertFalse(File(root, "models/gated-hi/pack.json").exists())
    }

    @Test
    fun import_unknownId_rejected() {
        val r = import(zip(mapOf("pack.json" to packJson("nope"), "m.onnx" to model, "tokens.txt" to tokens)))
        assertEquals(FailReason.WRONG_PACK, (r as InstallResult.Failed).reason)
    }

    @Test
    fun import_nonImportOnlyPack_rejected() {
        val r = import(zip(mapOf("pack.json" to packJson("public-en"), "m.onnx" to model, "tokens.txt" to tokens)))
        assertEquals(FailReason.WRONG_PACK, (r as InstallResult.Failed).reason)
    }

    @Test
    fun import_tamperedFile_rejectedChecksum() {
        val bad = model.copyOf().also { it[0] = 'X'.code.toByte() }
        val r = import(zip(mapOf("pack.json" to packJson("gated-hi"), "m.onnx" to bad, "tokens.txt" to tokens)))
        assertEquals(FailReason.CHECKSUM, (r as InstallResult.Failed).reason)
        assertFalse(File(root, "models/gated-hi").exists())
    }

    @Test
    fun import_zipSlipEntry_rejectedUnsafePath() {
        val r = import(zip(mapOf("pack.json" to packJson("gated-hi"), "../../evil.txt" to model)))
        assertEquals(FailReason.UNSAFE_PATH, (r as InstallResult.Failed).reason)
        assertFalse(File(root, "evil.txt").exists())
    }

    @Test
    fun import_missingPackJson_rejectedWrongPack() {
        val r = import(zip(mapOf("m.onnx" to model, "tokens.txt" to tokens)))
        assertEquals(FailReason.WRONG_PACK, (r as InstallResult.Failed).reason)
        assertTrue(File(root, "staging").listFiles().isNullOrEmpty())
    }
}
