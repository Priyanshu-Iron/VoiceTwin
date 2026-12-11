package com.voicetwin.models

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

sealed interface DownloadResult {
    data class Ok(val file: File) : DownloadResult
    data class Failed(val reason: FailReason, val detail: String) : DownloadResult
}

/**
 * Downloads [Download.url] to `dest` via `dest.part`, resuming with an HTTP Range request.
 * A 206 appends; a 200 restarts from zero. The SHA-256 is checked before `.part` becomes `dest`.
 * Cancelling the coroutine keeps `.part` so the next call resumes.
 */
class HttpDownloader(
    private val client: OkHttpClient,
    private val spaceProvider: (File) -> Long = File::getUsableSpace,
) {
    suspend fun download(
        d: Download,
        dest: File,
        onProgress: (done: Long, total: Long) -> Unit = { _, _ -> },
    ): DownloadResult = withContext(Dispatchers.IO) {
        dest.parentFile?.mkdirs()
        val part = File(dest.parentFile, dest.name + ".part")
        var have = if (part.exists()) part.length() else 0L
        if (have > d.size) { part.delete(); have = 0 }

        val needed = d.size - have + HEADROOM
        if (spaceProvider(dest.parentFile ?: dest) < needed) {
            return@withContext DownloadResult.Failed(FailReason.NO_SPACE, "need $needed bytes")
        }

        if (have < d.size) {
            val req = Request.Builder().url(d.url).apply { if (have > 0) header("Range", "bytes=$have-") }.build()
            val call = client.newCall(req)
            // A blocking socket read ignores coroutine cancellation; cancelling the call aborts it.
            val watcher = launch { try { awaitCancellation() } finally { call.cancel() } }
            try {
                call.execute().use { resp ->
                    val append = when {
                        resp.code == 206 && resp.header("Content-Range")?.startsWith("bytes $have-") == true -> true
                        resp.code == 200 -> false
                        else -> return@withContext DownloadResult.Failed(FailReason.IO, "HTTP ${resp.code}")
                    }
                    if (!append) have = 0
                    val source = resp.body.byteStream()
                    FileOutputStream(part, append).use { out ->
                        val buf = ByteArray(1 shl 16)
                        while (true) {
                            ensureActive()
                            val n = source.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            have += n
                            onProgress(have, d.size)
                        }
                    }
                }
            } catch (e: IOException) {
                ensureActive()
                return@withContext DownloadResult.Failed(FailReason.IO, e.message ?: "io error")
            } finally {
                watcher.cancel()
            }
        }

        if (Sha256.of(part) != d.sha256) {
            part.delete()
            return@withContext DownloadResult.Failed(FailReason.CHECKSUM, d.url)
        }
        dest.delete()
        if (!part.renameTo(dest)) return@withContext DownloadResult.Failed(FailReason.IO, "rename ${part.name}")
        DownloadResult.Ok(dest)
    }

    private companion object {
        const val HEADROOM = 64L shl 20 // 64 MiB
    }
}
