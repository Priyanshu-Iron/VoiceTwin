package com.voicetwin.models

import java.io.File
import java.io.InputStream
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface PackState {
    data object NotInstalled : PackState
    data object Queued : PackState
    data class Downloading(val done: Long, val total: Long) : PackState
    data object Installing : PackState
    data class Installed(val bytes: Long) : PackState
    data class Corrupt(val files: List<String>) : PackState
    data class Failed(val reason: FailReason, val detail: String) : PackState
}

/** What the background download machinery reports per pack id. */
sealed interface LaunchStatus {
    data object Queued : LaunchStatus
    data class Running(val done: Long, val total: Long) : LaunchStatus
    data object Installing : LaunchStatus
    data object Succeeded : LaunchStatus
    data class Failed(val reason: FailReason, val detail: String) : LaunchStatus
    data object Cancelled : LaunchStatus
}

interface DownloadLauncher {
    val status: Flow<Map<String, LaunchStatus>>
    fun enqueue(id: String)
    fun cancel(id: String)
}

/**
 * Single source of truth for model packs: on-disk state (quick size check, or full SHA-256 on
 * [verify]) merged with background download status.
 */
class ModelRepository(
    val manifest: Manifest,
    private val modelsRoot: File,
    private val installer: PackInstaller,
    private val importer: PackImporter,
    private val launcher: DownloadLauncher,
    scope: CoroutineScope,
) {
    private val disk = MutableStateFlow<Map<String, PackState>>(manifest.packs.associate { it.id to PackState.NotInstalled })

    init {
        // Off the caller's thread: finish any interrupted install swap, then read disk state.
        scope.launch {
            installer.recover()
            refresh()
        }
    }

    val packs: StateFlow<List<Pair<PackEntry, PackState>>> =
        combine(disk, launcher.status) { d, l ->
            manifest.packs.map { p -> p to merge(p, d.getValue(p.id), l[p.id]) }
        }.stateIn(scope, SharingStarted.Eagerly, manifest.packs.map { it to disk.value.getValue(it.id) })

    fun download(id: String) {
        val entry = manifest.pack(id) ?: return
        if (entry.importOnly) return
        val now = packs.value.firstOrNull { it.first.id == id }?.second
        if (now is PackState.Queued || now is PackState.Downloading || now is PackState.Installing) return
        launcher.enqueue(id)
    }

    fun cancel(id: String) = launcher.cancel(id)

    suspend fun import(open: () -> InputStream): InstallResult {
        val r = importer.import(open)
        refresh()
        return r
    }

    /** Full SHA-256 check of every listed file. */
    suspend fun verify(id: String): PackState = withContext(Dispatchers.IO) {
        val entry = manifest.pack(id) ?: return@withContext PackState.NotInstalled
        val dir = File(modelsRoot, id)
        val state = if (!dir.isDirectory) {
            PackState.NotInstalled
        } else {
            val bad = entry.files.filter { f ->
                val file = File(dir, f.path)
                !file.isFile || Sha256.of(file) != f.sha256
            }.map { it.path }
            if (bad.isEmpty()) PackState.Installed(entry.totalBytes) else PackState.Corrupt(bad)
        }
        disk.update { it + (id to state) }
        state
    }

    suspend fun delete(id: String) = withContext(Dispatchers.IO) {
        launcher.cancel(id)
        File(modelsRoot, id).deleteRecursively()
        disk.update { it + (id to PackState.NotInstalled) }
    }

    /** Absolute path of [file] in pack [id], or null unless the pack is installed and intact. */
    fun pathOf(id: String, file: String): File? {
        val entry = manifest.pack(id) ?: return null
        val state = quickState(entry)
        disk.update { it + (id to state) }
        if (state !is PackState.Installed || entry.files.none { it.path == file }) return null
        return File(File(modelsRoot, id), file)
    }

    fun totalBytes(): Long = disk.value.values.sumOf { (it as? PackState.Installed)?.bytes ?: 0L }

    /** Re-reads on-disk state (cheap: existence + size). */
    fun refresh() {
        disk.value = manifest.packs.associate { it.id to quickState(it) }
    }

    private fun merge(p: PackEntry, disk: PackState, launch: LaunchStatus?): PackState = when (launch) {
        LaunchStatus.Queued -> PackState.Queued
        is LaunchStatus.Running -> PackState.Downloading(launch.done, launch.total)
        LaunchStatus.Installing -> PackState.Installing
        is LaunchStatus.Failed -> PackState.Failed(launch.reason, launch.detail)
        LaunchStatus.Succeeded -> quickState(p)
        LaunchStatus.Cancelled, null -> disk
    }

    private fun quickState(entry: PackEntry): PackState {
        val dir = File(modelsRoot, entry.id)
        if (!dir.isDirectory) return PackState.NotInstalled
        val bad = entry.files.filter { f -> File(dir, f.path).let { !it.isFile || it.length() != f.size } }.map { it.path }
        return if (bad.isEmpty()) PackState.Installed(entry.totalBytes) else PackState.Corrupt(bad)
    }
}
