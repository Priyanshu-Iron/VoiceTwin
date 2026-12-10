package com.voicetwin.engine.api

import java.io.File

/** Resolves a file of an installed model pack, or null if the pack is missing or damaged. */
fun interface PackPaths {
    fun pathOf(packId: String, file: String): File?
}

class MissingModelException(val packIds: List<String>) : Exception("missing model packs: $packIds")
