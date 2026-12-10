package com.voicetwin.models

import java.io.File
import java.io.IOException
import java.io.InputStream
import org.apache.commons.compress.archivers.ArchiveEntry
import org.apache.commons.compress.archivers.ArchiveInputStream
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.archivers.zip.ZipArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream

class UnsafePathException(entry: String) : IOException("unsafe archive entry: $entry")

object SafePaths {
    /** Resolves [entryName] under [root], refusing absolute paths and anything escaping [root]. */
    fun resolveInside(root: File, entryName: String): File {
        val name = entryName.replace('\\', '/')
        if (name.startsWith("/") || Regex("^[A-Za-z]:").containsMatchIn(name)) throw UnsafePathException(entryName)
        val target = File(root, name)
        if (!PackInstaller.isInside(root, target)) throw UnsafePathException(entryName)
        return target
    }
}

object ArchiveExtractor {
    /**
     * Extracts only the regular-file entries named in [keep] into [into]. Every entry name is
     * checked first, so an escaping entry fails the whole extraction even if it isn't kept.
     */
    fun extract(archive: File, type: Archive, into: File, keep: Set<String>) {
        into.mkdirs()
        open(archive, type).use { input -> extractStream(input, into, keep) }
    }

    fun extractStream(input: ArchiveInputStream<out ArchiveEntry>, into: File, keep: Set<String>) {
        while (true) {
            val e = input.nextEntry ?: break
            val target = SafePaths.resolveInside(into, e.name)
            if (e.isDirectory) continue
            if (e is TarArchiveEntry && !e.isFile) continue // links, devices
            val rel = e.name.replace('\\', '/').removePrefix("./")
            if (rel !in keep) continue
            target.parentFile?.mkdirs()
            target.outputStream().use { input.copyTo(it, 1 shl 16) }
        }
    }

    private fun open(archive: File, type: Archive): ArchiveInputStream<out ArchiveEntry> {
        val raw: InputStream = archive.inputStream().buffered(1 shl 16)
        return when (type) {
            Archive.TAR_BZ2 -> TarArchiveInputStream(BZip2CompressorInputStream(raw))
            Archive.ZIP -> ZipArchiveInputStream(raw)
            Archive.NONE -> { raw.close(); throw IllegalArgumentException("not an archive") }
        }
    }
}
