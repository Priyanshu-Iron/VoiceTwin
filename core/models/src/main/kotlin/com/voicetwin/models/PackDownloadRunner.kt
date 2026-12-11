package com.voicetwin.models

import java.io.File
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class PackProgress(val done: Long, val total: Long, val installing: Boolean = false)

/**
 * Downloads every [Download] of a pack into `dlRoot/<id>/` (resumable), extracts/moves the listed
 * files into a fresh staging dir, then hands it to [PackInstaller]. Partial downloads are kept
 * for resume; staging is always cleaned up; a previous install is never touched on failure.
 */
class PackDownloadRunner(
    private val manifest: Manifest,
    private val downloader: HttpDownloader,
    private val installer: PackInstaller,
    private val dlRoot: File,
    private val stagingRoot: File,
) {
    suspend fun run(id: String, onProgress: (PackProgress) -> Unit): InstallResult = withContext(Dispatchers.IO) {
        val entry = manifest.pack(id)
            ?: return@withContext InstallResult.Failed(FailReason.WRONG_PACK, "unknown pack $id")
        if (entry.importOnly) return@withContext InstallResult.Failed(FailReason.WRONG_PACK, "$id is import-only")

        val dir = File(dlRoot, id)
        val total = entry.downloads.sumOf { it.size }
        var before = 0L
        val files = mutableListOf<Pair<Download, File>>()
        for (d in entry.downloads) {
            val dest = File(dir, d.url.substringAfterLast('/').substringBefore('?'))
            val base = before
            when (val r = downloader.download(d, dest) { done, _ -> onProgress(PackProgress(base + done, total)) }) {
                is DownloadResult.Failed -> return@withContext InstallResult.Failed(r.reason, r.detail)
                is DownloadResult.Ok -> files += d to r.file
            }
            before += d.size
            onProgress(PackProgress(before, total))
        }

        onProgress(PackProgress(total, total, installing = true))
        val staging = File(stagingRoot, "$id-${UUID.randomUUID()}")
        try {
            val keep = entry.files.map { it.path }.toSet()
            for ((d, f) in files) {
                if (d.archive == Archive.NONE) {
                    val target = SafePaths.resolveInside(staging, f.name)
                    target.parentFile?.mkdirs()
                    moveOrCopy(f, target)
                } else {
                    ArchiveExtractor.extract(f, d.archive, staging, keep)
                }
            }
            val result = installer.install(entry, staging)
            if (result is InstallResult.Ok) dir.deleteRecursively()
            result
        } catch (e: UnsafePathException) {
            InstallResult.Failed(FailReason.UNSAFE_PATH, e.message ?: "unsafe path")
        } catch (e: IOException) {
            InstallResult.Failed(FailReason.IO, e.message ?: "extract failed")
        } finally {
            staging.deleteRecursively()
        }
    }

    private fun moveOrCopy(src: File, dst: File) {
        if (!src.renameTo(dst)) {
            src.copyTo(dst, overwrite = true)
            src.delete()
        }
    }
}
