package com.voicetwin.models

import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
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

class HttpDownloaderTest {
    private lateinit var server: MockWebServer
    private lateinit var dir: File
    private val body = ByteArray(200_000) { (it * 31 % 251).toByte() }
    private val sha = MessageDigest.getInstance("SHA-256").digest(body).joinToString("") { "%02x".format(it) }
    private val client = OkHttpClient()

    @Before
    fun setUp() {
        server = MockWebServer().apply { start() }
        dir = Files.createTempDirectory("dl").toFile()
    }

    @After
    fun tearDown() = server.shutdown()

    private fun dl(sha256: String = sha) = Download(server.url("/f.bin").toString(), sha256, body.size.toLong())
    private fun part(dest: File) = File(dest.parentFile, dest.name + ".part")

    @Test
    fun resumes_fromPartialFile_with206() = runBlocking {
        val dest = File(dir, "f.bin")
        val have = body.size * 4 / 10
        part(dest).writeBytes(body.copyOfRange(0, have))
        server.enqueue(MockResponse().setResponseCode(206)
            .setHeader("Content-Range", "bytes $have-${body.size - 1}/${body.size}")
            .setBody(Buffer().write(body.copyOfRange(have, body.size))))

        val r = HttpDownloader(client).download(dl(), dest)

        assertTrue(r is DownloadResult.Ok)
        assertEquals("bytes=$have-", server.takeRequest().getHeader("Range"))
        assertArrayEquals(body, dest.readBytes())
        assertFalse(part(dest).exists())
    }

    @Test
    fun restarts_whenServerIgnoresRange() = runBlocking {
        val dest = File(dir, "f.bin")
        part(dest).writeBytes(body.copyOfRange(0, 1000))
        server.enqueue(MockResponse().setResponseCode(200).setBody(Buffer().write(body)))

        val r = HttpDownloader(client).download(dl(), dest)

        assertTrue(r is DownloadResult.Ok)
        assertEquals(body.size.toLong(), dest.length())
        assertArrayEquals(body, dest.readBytes())
    }

    @Test
    fun checksumMismatch_deletesPart_andFails() = runBlocking {
        val dest = File(dir, "f.bin")
        server.enqueue(MockResponse().setBody(Buffer().write(body)))

        val r = HttpDownloader(client).download(dl(sha256 = "0".repeat(64)), dest)

        assertEquals(FailReason.CHECKSUM, (r as DownloadResult.Failed).reason)
        assertFalse(dest.exists())
        assertFalse(part(dest).exists())
    }

    @Test
    fun cancellation_keepsPart_forLaterResume() = runBlocking {
        val dest = File(dir, "f.bin")
        server.enqueue(MockResponse().setBody(Buffer().write(body)).throttleBody(8_192, 50, TimeUnit.MILLISECONDS))

        val job = launch(Dispatchers.IO) { HttpDownloader(client).download(dl(), dest) }
        while (!part(dest).exists() || part(dest).length() < 16_384) delay(20)
        job.cancelAndJoin()

        assertTrue(part(dest).exists())
        assertTrue(part(dest).length() in 1 until body.size)
        assertFalse(dest.exists())
    }

    @Test
    fun cancellation_duringStalledRead_returnsPromptly() = runBlocking {
        val dest = File(dir, "f.bin")
        // 1 KiB, then the body stalls for 10 s
        server.enqueue(MockResponse().setBody(Buffer().write(body)).throttleBody(1_024, 10, TimeUnit.SECONDS))

        val job = launch(Dispatchers.IO) { HttpDownloader(client).download(dl(), dest) }
        while (!part(dest).exists() || part(dest).length() < 1_024) delay(20)
        val t0 = System.nanoTime()
        job.cancelAndJoin()
        val ms = (System.nanoTime() - t0) / 1_000_000

        assertTrue("cancel took $ms ms", ms < 2_000)
        assertTrue(part(dest).exists())
    }

    @Test
    fun noSpace_failsBeforeRequest() = runBlocking {
        val dest = File(dir, "f.bin")
        val r = HttpDownloader(client, spaceProvider = { 1L }).download(dl(), dest)

        assertEquals(FailReason.NO_SPACE, (r as DownloadResult.Failed).reason)
        assertEquals(0, server.requestCount)
    }
}
