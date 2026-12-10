package com.voicetwin.models

import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test

class ArchiveExtractorTest {
    private lateinit var root: File

    @Before
    fun setUp() {
        root = Files.createTempDirectory("ax").toFile()
    }

    private fun tarBz2(name: String, entries: Map<String, String>): File {
        val f = File(root, name)
        TarArchiveOutputStream(BZip2CompressorOutputStream(f.outputStream())).use { tar ->
            for ((path, text) in entries) {
                val bytes = text.toByteArray()
                tar.putArchiveEntry(TarArchiveEntry(path).apply { size = bytes.size.toLong() })
                tar.write(bytes)
                tar.closeArchiveEntry()
            }
        }
        return f
    }

    @Test
    fun extract_tarBz2_keepsOnlyListed() {
        val arc = tarBz2("a.tar.bz2", mapOf("pack/model.onnx" to "M", "pack/tokens.txt" to "T", "pack/test_wavs/x.wav" to "W"))
        val into = File(root, "out")

        ArchiveExtractor.extract(arc, Archive.TAR_BZ2, into, keep = setOf("pack/model.onnx", "pack/tokens.txt"))

        assertEquals(setOf("pack/model.onnx", "pack/tokens.txt"),
            into.walkTopDown().filter { it.isFile }.map { it.relativeTo(into).invariantSeparatorsPath }.toSet())
        assertEquals("M", File(into, "pack/model.onnx").readText())
    }

    @Test
    fun extract_rejectsZipSlip() {
        val arc = File(root, "evil.zip")
        ZipOutputStream(arc.outputStream()).use { z ->
            z.putNextEntry(ZipEntry("../evil.txt")); z.write("x".toByteArray()); z.closeEntry()
        }
        val into = File(root, "out")

        assertThrows(UnsafePathException::class.java) {
            ArchiveExtractor.extract(arc, Archive.ZIP, into, keep = setOf("../evil.txt"))
        }
        assertFalse(File(root, "evil.txt").exists())
    }

    @Test
    fun extract_rejectsTarSlip() {
        val arc = tarBz2("evil.tar.bz2", mapOf("../../evil.txt" to "x"))
        assertThrows(UnsafePathException::class.java) {
            ArchiveExtractor.extract(arc, Archive.TAR_BZ2, File(root, "out"), keep = setOf("../../evil.txt"))
        }
    }
}
