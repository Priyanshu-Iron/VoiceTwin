package com.voicetwin.models

import com.voicetwin.models.TestPacks.sha
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class PackDownloadRunnerTest {
    private lateinit var server: MockWebServer
    private lateinit var root: File
    private val model = ByteArray(5_000) { it.toByte() }
    private val tokens = "x\t0\n".toByteArray()
    private val lexicon = "hello h e l o\n".toByteArray()

    @Before
    fun setUp() {
        server = MockWebServer().apply { start() }
        root = Files.createTempDirectory("run").toFile()
    }

    @After
    fun tearDown() = server.shutdown()

    private fun runner(m: Manifest) = PackDownloadRunner(
        m, HttpDownloader(OkHttpClient()), PackInstaller(File(root, "models")), File(root, "dl"), File(root, "staging"),
    )

    @Test
    fun run_downloadsExtractsInstalls_tarBz2PlusPlainFile() = runBlocking {
        val arc = TestPacks.tarBz2(mapOf("pk/m.onnx" to model, "pk/tokens.txt" to tokens, "pk/test_wavs/a.wav" to byteArrayOf(1)))
        server.enqueue(MockResponse().setBody(Buffer().write(arc)))
        server.enqueue(MockResponse().setBody(Buffer().write(lexicon)))
        val entry = TestPacks.entry(
            "en", mapOf("pk/m.onnx" to model, "pk/tokens.txt" to tokens, "lexicon.txt" to lexicon),
            downloads = listOf(
                Download(server.url("/a.tar.bz2").toString(), sha(arc), arc.size.toLong(), Archive.TAR_BZ2),
                Download(server.url("/lexicon.txt").toString(), sha(lexicon), lexicon.size.toLong()),
            ),
        )
        val progress = mutableListOf<PackProgress>()

        val r = runner(Manifest(1, listOf(entry))).run("en") { progress += it }

        assertTrue(r is InstallResult.Ok)
        assertArrayEquals(model, File(root, "models/en/pk/m.onnx").readBytes())
        assertArrayEquals(lexicon, File(root, "models/en/lexicon.txt").readBytes())
        assertFalse(File(root, "models/en/pk/test_wavs/a.wav").exists())
        assertFalse(File(root, "dl/en").exists())
        assertEquals((arc.size + lexicon.size).toLong(), progress.last { !it.installing }.done)
        assertTrue(progress.last().installing)
    }

    @Test
    fun run_extractionFailure_cleansStaging_keepsPreviousInstall() = runBlocking {
        val good = TestPacks.entry("en", mapOf("m.onnx" to model))
        File(root, "models/en").mkdirs(); File(root, "models/en/m.onnx").writeBytes(model)
        val corrupt = "this is not bzip2".toByteArray()
        server.enqueue(MockResponse().setBody(Buffer().write(corrupt)))
        val entry = good.copy(downloads = listOf(Download(server.url("/a.tar.bz2").toString(), sha(corrupt), corrupt.size.toLong(), Archive.TAR_BZ2)))

        val r = runner(Manifest(1, listOf(entry))).run("en") {}

        assertEquals(FailReason.IO, (r as InstallResult.Failed).reason)
        assertArrayEquals(model, File(root, "models/en/m.onnx").readBytes())
        assertTrue(File(root, "staging").listFiles().isNullOrEmpty())
    }

    @Test
    fun run_httpError_keepsPartialForResume_andFails() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(503))
        val entry = TestPacks.entry("en", mapOf("m.onnx" to model),
            downloads = listOf(Download(server.url("/m.onnx").toString(), sha(model), model.size.toLong())))

        val r = runner(Manifest(1, listOf(entry))).run("en") {}

        assertEquals(FailReason.IO, (r as InstallResult.Failed).reason)
        assertFalse(File(root, "models/en").exists())
    }

    @Test
    fun run_importOnlyPack_refused() = runBlocking {
        val entry = TestPacks.entry("hi", mapOf("m.onnx" to model), importOnly = true)
        val r = runner(Manifest(1, listOf(entry))).run("hi") {}
        assertEquals(FailReason.WRONG_PACK, (r as InstallResult.Failed).reason)
    }
}
