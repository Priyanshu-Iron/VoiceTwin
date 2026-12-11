package com.voicetwin.models

import java.io.File
import java.io.IOException

enum class FailReason { CHECKSUM, MISSING_FILE, UNSAFE_PATH, IO, NO_SPACE, WRONG_PACK }

sealed interface InstallResult {
    data class Ok(val dir: File, val bytes: Long) : InstallResult
    data class Failed(val reason: FailReason, val detail: String) : InstallResult
}

/**
 * Installs a verified pack into `modelsRoot/<id>/`.
 *
 * Every listed file is verified in the staging directory first. The swap is
 * `<id>` -> `<id>.old`, staging -> `<id>.new` -> `<id>`, delete `<id>.old`, so a crash at any point
 * leaves either the old or the new complete install; [recover] finishes an interrupted swap.
 */
class PackInstaller(private val modelsRoot: File) {

    fun install(entry: PackEntry, staging: File): InstallResult {
        val failure = verify(entry, staging)
        if (failure != null) return failure
        return try {
            modelsRoot.mkdirs()
            val fresh = File(modelsRoot, "${entry.id}.new")
            fresh.deleteRecursively()
            // Keep only the listed files.
            for (f in entry.files) {
                val dst = File(fresh, f.path)
                dst.parentFile?.mkdirs()
                if (!File(staging, f.path).renameTo(dst)) throw IOException("move ${f.path}")
            }
            staging.deleteRecursively()
            swapIn(entry.id)
            val dir = File(modelsRoot, entry.id)
            InstallResult.Ok(dir, entry.files.sumOf { File(dir, it.path).length() })
        } catch (e: IOException) {
            File(modelsRoot, "${entry.id}.new").deleteRecursively()
            InstallResult.Failed(FailReason.IO, e.message ?: "io error")
        }
    }

    /** Checks every listed file in [dir]; null when all are present and match. */
    fun verify(entry: PackEntry, dir: File): InstallResult.Failed? {
        for (f in entry.files) {
            val file = File(dir, f.path)
            if (!isInside(dir, file)) return InstallResult.Failed(FailReason.UNSAFE_PATH, f.path)
            if (!file.isFile) return InstallResult.Failed(FailReason.MISSING_FILE, f.path)
            if (Sha256.of(file) != f.sha256) return InstallResult.Failed(FailReason.CHECKSUM, f.path)
        }
        return null
    }

    /** Finishes or rolls back any swap interrupted by a crash. Call once at startup. */
    fun recover() {
        val names = modelsRoot.list()?.toList() ?: return
        val ids = names.mapNotNull { n ->
            when {
                n.endsWith(".new") -> n.removeSuffix(".new")
                n.endsWith(".old") -> n.removeSuffix(".old")
                else -> null
            }
        }.toSet()
        for (id in ids) {
            val cur = File(modelsRoot, id)
            val new = File(modelsRoot, "$id.new")
            val old = File(modelsRoot, "$id.old")
            if (!cur.exists()) {
                // .new only exists after full verification, so it wins over .old.
                when {
                    new.isDirectory -> new.renameTo(cur)
                    old.isDirectory -> old.renameTo(cur)
                }
            }
            new.deleteRecursively()
            old.deleteRecursively()
        }
    }

    private fun swapIn(id: String) {
        val cur = File(modelsRoot, id)
        val new = File(modelsRoot, "$id.new")
        val old = File(modelsRoot, "$id.old")
        old.deleteRecursively()
        if (cur.exists() && !cur.renameTo(old)) throw IOException("rename $id -> $id.old")
        if (!new.renameTo(cur)) {
            old.renameTo(cur)
            throw IOException("rename $id.new -> $id")
        }
        old.deleteRecursively()
    }

    companion object {
        fun isInside(root: File, child: File): Boolean {
            val r = root.canonicalFile
            var c: File? = child.canonicalFile
            while (c != null) {
                if (c == r) return true
                c = c.parentFile
            }
            return false
        }
    }
}
