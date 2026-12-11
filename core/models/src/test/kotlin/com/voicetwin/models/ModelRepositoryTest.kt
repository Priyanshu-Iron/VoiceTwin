package com.voicetwin.models

import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ModelRepositoryTest {
    private class FakeLauncher : DownloadLauncher {
        override val status = MutableStateFlow<Map<String, LaunchStatus>>(emptyMap())
        val enqueued = mutableListOf<String>()
        val cancelled = mutableListOf<String>()
        override fun enqueue(id: String) { enqueued += id; status.value = status.value + (id to LaunchStatus.Queued) }
        override fun cancel(id: String) { cancelled += id }
    }

    private lateinit var root: File
    private lateinit var launcher: FakeLauncher
    private lateinit var repo: ModelRepository
    private val a = "alpha".toByteArray()
    private val b = "beta".toByteArray()
    private val entry = TestPacks.entry("en", mapOf("a.bin" to a, "d/b.bin" to b),
        downloads = listOf(Download("https://x/a", TestPacks.sha(a), a.size.toLong())))

    @Before
    fun setUp() {
        root = Files.createTempDirectory("repo").toFile()
        launcher = FakeLauncher()
        val models = File(root, "models")
        val installer = PackInstaller(models)
        val manifest = Manifest(1, listOf(entry))
        repo = ModelRepository(manifest, models, installer, PackImporter(manifest, installer, File(root, "staging")),
            launcher, TestScope(UnconfinedTestDispatcher()))
    }

    private fun install() {
        File(root, "models/en/d").mkdirs()
        File(root, "models/en/a.bin").writeBytes(a)
        File(root, "models/en/d/b.bin").writeBytes(b)
        repo.refresh()
    }

    private fun state() = runBlocking { repo.packs.first().single().second }

    @Test
    fun verify_detectsModifiedFile_asCorrupt() = runBlocking {
        install()
        File(root, "models/en/a.bin").writeBytes("ALPHA".toByteArray()) // same size, different bytes
        assertEquals(PackState.Corrupt(listOf("a.bin")), repo.verify("en"))
        assertEquals(PackState.Corrupt(listOf("a.bin")), state())
    }

    @Test
    fun verify_detectsMissingFile_asCorrupt() = runBlocking {
        install()
        File(root, "models/en/d/b.bin").delete()
        assertEquals(PackState.Corrupt(listOf("d/b.bin")), repo.verify("en"))
    }

    @Test
    fun verify_intactPack_isInstalled() = runBlocking {
        install()
        assertEquals(PackState.Installed((a.size + b.size).toLong()), repo.verify("en"))
    }

    @Test
    fun pathOf_returnsNull_unlessInstalled() {
        assertNull(repo.pathOf("en", "a.bin"))
        install()
        assertNotNull(repo.pathOf("en", "a.bin"))
        File(root, "models/en/d/b.bin").delete()
        assertNull(repo.pathOf("en", "a.bin"))
    }

    @Test
    fun download_whileQueued_isIgnored() {
        repo.download("en")
        repo.download("en")
        assertEquals(listOf("en"), launcher.enqueued)
        assertEquals(PackState.Queued, state())
    }

    @Test
    fun launcherProgressAndFailure_mapToPackState() {
        launcher.status.value = mapOf("en" to LaunchStatus.Running(10, 100))
        assertEquals(PackState.Downloading(10, 100), state())
        launcher.status.value = mapOf("en" to LaunchStatus.Failed(FailReason.NO_SPACE, "need 1 GB"))
        assertEquals(PackState.Failed(FailReason.NO_SPACE, "need 1 GB"), state())
    }

    @Test
    fun launcherSuccess_showsInstalledFromDisk() {
        install()
        launcher.status.value = mapOf("en" to LaunchStatus.Succeeded)
        assertEquals(PackState.Installed((a.size + b.size).toLong()), state())
    }

    @Test
    fun delete_removesDir_andStateNotInstalled() = runBlocking {
        install()
        repo.delete("en")
        assertTrue(!File(root, "models/en").exists())
        assertEquals(listOf("en"), launcher.cancelled)
        assertEquals(PackState.NotInstalled, state())
        assertEquals(0L, repo.totalBytes())
    }
}
