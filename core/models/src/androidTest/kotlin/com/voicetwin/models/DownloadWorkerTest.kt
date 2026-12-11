package com.voicetwin.models

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.ListenableWorker
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import androidx.work.workDataOf
import com.voicetwin.models.work.ModelDownloadWorker
import com.voicetwin.models.work.ModelsWorkerFactory
import com.voicetwin.models.work.WorkManagerLauncher
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorOutputStream
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DownloadWorkerTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private lateinit var server: MockWebServer
    private lateinit var root: File
    private val model = ByteArray(4_096) { (it % 7).toByte() }

    private fun sha(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

    private fun tarBz2(entries: Map<String, ByteArray>): ByteArray = ByteArrayOutputStream().also { bos ->
        TarArchiveOutputStream(BZip2CompressorOutputStream(bos)).use { tar ->
            for ((p, b) in entries) {
                tar.putArchiveEntry(TarArchiveEntry(p).apply { size = b.size.toLong() })
                tar.write(b); tar.closeArchiveEntry()
            }
        }
    }.toByteArray()

    @Before
    fun setUp() {
        server = MockWebServer().apply { start() }
        root = File(ctx.cacheDir, "dwt").apply { deleteRecursively(); mkdirs() }
    }

    @After
    fun tearDown() {
        server.shutdown()
        root.deleteRecursively()
    }

    @Test
    fun worker_downloadsExtractsInstalls_tinyTarBz2() = runBlocking {
        val arc = tarBz2(mapOf("pk/m.onnx" to model, "pk/extra.txt" to byteArrayOf(1)))
        server.enqueue(MockResponse().setBody(Buffer().write(arc)))
        val entry = PackEntry("tiny", "test", "Tiny", "MIT", "https://x", false, false, false,
            listOf(Download(server.url("/tiny.tar.bz2").toString(), sha(arc), arc.size.toLong(), Archive.TAR_BZ2)),
            listOf(PackFile("pk/m.onnx", sha(model), model.size.toLong())))
        val runner = PackDownloadRunner(Manifest(1, listOf(entry)), HttpDownloader(OkHttpClient()),
            PackInstaller(File(root, "models")), File(root, "dl"), File(root, "staging"))

        val worker = TestListenableWorkerBuilder<ModelDownloadWorker>(ctx)
            .setWorkerFactory(ModelsWorkerFactory(runner))
            .setInputData(workDataOf(ModelDownloadWorker.KEY_PACK_ID to "tiny"))
            .build()
        val result = worker.doWork()

        assertEquals(ListenableWorker.Result.success(), result)
        assertArrayEquals(model, File(root, "models/tiny/pk/m.onnx").readBytes())
        assertTrue(!File(root, "models/tiny/pk/extra.txt").exists())
    }

    @Test
    fun download_twice_enqueuesOnce() {
        WorkManagerTestInitHelper.initializeTestWorkManager(ctx)
        val wm = WorkManager.getInstance(ctx)
        val launcher = WorkManagerLauncher(wm)

        launcher.enqueue("vocos-24k")
        launcher.enqueue("vocos-24k")

        val infos = wm.getWorkInfosForUniqueWork(WorkManagerLauncher.uniqueName("vocos-24k")).get()
        assertEquals(1, infos.size)
        assertEquals(WorkInfo.State.ENQUEUED, infos.single().state) // network constraint unmet in test WM
    }
}
