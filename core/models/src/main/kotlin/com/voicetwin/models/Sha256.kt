package com.voicetwin.models

import java.io.File
import java.security.MessageDigest

object Sha256 {
    /** Lowercase hex SHA-256 of [file], streamed in 1 MiB chunks. */
    fun of(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(1 shl 20)
        file.inputStream().use { input ->
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }
}
