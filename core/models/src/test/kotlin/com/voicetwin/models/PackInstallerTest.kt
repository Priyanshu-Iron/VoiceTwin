package com.voicetwin.models

import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class PackInstallerTest {
    private lateinit var root: File
    private lateinit var models: File
    private lateinit var installer: PackInstaller

    private fun sha(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

    private val a = "alpha".toByteArray()
    private val b = "beta-beta".toByteArray()
    private val entry = PackEntry(
        id = "demo", engine = "test", title = "Demo", license = "MIT", licenseUrl = "https://x",
        nonCommercial = false, gated = false, importOnly = true, downloads = emptyList(),
        files = listOf(PackFile("a.bin", sha(a), a.size.toLong()), PackFile("sub/b.bin", sha(b), b.size.toLong())),
    )

    private fun staging(aBytes: ByteArray = a, withB: Boolean = true): File {
        val s = Files.createTempDirectory(root.toPath(), "stage").toFile()
        File(s, "a.bin").writeBytes(aBytes)
        if (withB) File(s, "sub").apply { mkdirs() }.resolve("b.bin").writeBytes(b)
        File(s, "junk.txt").writeText("not listed")
        return s
    }

    @Before
    fun setUp() {
        root = Files.createTempDirectory("vt").toFile()
        models = File(root, "models")
        installer = PackInstaller(models)
    }

    @Test
    fun install_movesVerifiedFilesAtomically() {
        val s = staging()
        val r = installer.install(entry, s)
        assertTrue(r is InstallResult.Ok)
        val dir = File(models, "demo")
        assertEquals(dir.canonicalFile, (r as InstallResult.Ok).dir.canonicalFile)
        assertEquals((a.size + b.size).toLong(), r.bytes)
        assertEquals(setOf("a.bin", "sub/b.bin"),
            dir.walkTopDown().filter { it.isFile }.map { it.relativeTo(dir).invariantSeparatorsPath }.toSet())
        assertFalse(s.exists())
    }

    @Test
    fun install_wrongHash_failsAndKeepsPreviousInstall() {
        assertTrue(installer.install(entry, staging()) is InstallResult.Ok)
        val bad = a.copyOf().also { it[0] = (it[0] + 1).toByte() }
        val r = installer.install(entry, staging(aBytes = bad))
        assertEquals(FailReason.CHECKSUM, (r as InstallResult.Failed).reason)
        assertArrayEquals(a, File(models, "demo/a.bin").readBytes())
        assertArrayEquals(b, File(models, "demo/sub/b.bin").readBytes())
    }

    @Test
    fun install_missingFile_fails() {
        val r = installer.install(entry, staging(withB = false))
        assertEquals(FailReason.MISSING_FILE, (r as InstallResult.Failed).reason)
        assertFalse(File(models, "demo").exists())
    }

    @Test
    fun recover_completesInterruptedSwap() {
        // crash after "demo" -> "demo.old" but before "demo.new" -> "demo"
        File(models, "demo.new").apply { mkdirs() }.resolve("a.bin").writeBytes(a)
        File(models, "demo.old").apply { mkdirs() }.resolve("a.bin").writeBytes("old".toByteArray())
        installer.recover()
        assertArrayEquals(a, File(models, "demo/a.bin").readBytes())
        assertFalse(File(models, "demo.new").exists())
        assertFalse(File(models, "demo.old").exists())
    }
}
