package com.voicetwin.models

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
enum class Archive { NONE, TAR_BZ2, ZIP }

@Serializable
data class Download(val url: String, val sha256: String, val size: Long, val archive: Archive = Archive.NONE)

/** A file kept in the installed pack, at [path] relative to the pack directory. */
@Serializable
data class PackFile(val path: String, val sha256: String, val size: Long)

@Serializable
data class PackEntry(
    val id: String,
    val engine: String,
    val title: String,
    val license: String,
    val licenseUrl: String,
    val nonCommercial: Boolean,
    val gated: Boolean,
    val importOnly: Boolean,
    val downloads: List<Download>,
    val files: List<PackFile>,
) {
    val totalBytes: Long get() = files.sumOf { it.size }
}

@Serializable
data class Manifest(val version: Int, val packs: List<PackEntry>) {
    fun pack(id: String): PackEntry? = packs.firstOrNull { it.id == id }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        fun parse(text: String): Manifest = json.decodeFromString(serializer(), text)

        /** The manifest bundled in this module's resources. */
        fun load(): Manifest {
            val stream = checkNotNull(Manifest::class.java.getResourceAsStream("/manifest.json")) {
                "manifest.json missing from resources"
            }
            return stream.bufferedReader().use { parse(it.readText()) }
        }
    }
}
