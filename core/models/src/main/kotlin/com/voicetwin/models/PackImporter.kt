package com.voicetwin.models

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import org.apache.commons.compress.archivers.zip.ZipArchiveInputStream

/** `pack.json` at the root of an import zip. */
@Serializable
data class PackHeader(val id: String, val version: Int)

/**
 * Imports a gated pack built by `tools/make_pack.py`: a zip with `pack.json` plus the files the
 * manifest lists for that pack. Only `importOnly` packs can be imported; every file is verified.
 */
class PackImporter(
    private val manifest: Manifest,
    private val installer: PackInstaller,
    private val stagingRoot: File,
) {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun import(input: () -> InputStream): InstallResult = withContext(Dispatchers.IO) {
        val staging = File(stagingRoot, "import-${UUID.randomUUID()}")
        try {
            val importable = manifest.packs.filter { it.importOnly }
            val keep = importable.flatMap { p -> p.files.map { it.path } }.toSet() + PACK_JSON
            input().use { raw ->
                ZipArchiveInputStream(raw.buffered(1 shl 16)).use { zip ->
                    ArchiveExtractor.extractStream(zip, staging, keep)
                }
            }
            val headerFile = File(staging, PACK_JSON)
            if (!headerFile.isFile) return@withContext fail(FailReason.WRONG_PACK, "pack.json missing")
            val header = try {
                json.decodeFromString(PackHeader.serializer(), headerFile.readText())
            } catch (e: SerializationException) {
                return@withContext fail(FailReason.WRONG_PACK, "pack.json unreadable")
            }
            val entry = importable.firstOrNull { it.id == header.id }
                ?: return@withContext fail(FailReason.WRONG_PACK, "not an importable pack: ${header.id}")
            installer.install(entry, staging)
        } catch (e: UnsafePathException) {
            fail(FailReason.UNSAFE_PATH, e.message ?: "unsafe path")
        } catch (e: IOException) {
            fail(FailReason.IO, e.message ?: "io error")
        } finally {
            staging.deleteRecursively()
        }
    }

    private fun fail(reason: FailReason, detail: String) = InstallResult.Failed(reason, detail)

    private companion object {
        const val PACK_JSON = "pack.json"
    }
}
