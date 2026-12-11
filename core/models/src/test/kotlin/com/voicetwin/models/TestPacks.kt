package com.voicetwin.models

import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorOutputStream

internal object TestPacks {
    fun sha(b: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

    fun tarBz2(entries: Map<String, ByteArray>): ByteArray = ByteArrayOutputStream().also { bos ->
        TarArchiveOutputStream(BZip2CompressorOutputStream(bos)).use { tar ->
            for ((path, bytes) in entries) {
                tar.putArchiveEntry(TarArchiveEntry(path).apply { size = bytes.size.toLong() })
                tar.write(bytes)
                tar.closeArchiveEntry()
            }
        }
    }.toByteArray()

    fun entry(id: String, files: Map<String, ByteArray>, downloads: List<Download> = emptyList(), importOnly: Boolean = false) =
        PackEntry(
            id = id, engine = "test", title = id, license = "MIT", licenseUrl = "https://x",
            nonCommercial = false, gated = importOnly, importOnly = importOnly, downloads = downloads,
            files = files.map { (p, b) -> PackFile(p, sha(b), b.size.toLong()) },
        )
}
