package com.voicetwin.ui.models

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.voicetwin.models.InstallResult
import com.voicetwin.models.ModelRepository
import com.voicetwin.models.PackEntry
import com.voicetwin.models.PackState
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.InputStream
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@HiltViewModel
class ModelsViewModel @Inject constructor(private val repo: ModelRepository) : ViewModel() {
    val packs: StateFlow<List<Pair<PackEntry, PackState>>> = repo.packs

    private val _busy = MutableStateFlow<Set<String>>(emptySet())
    /** Packs with a verify, delete or import running (their buttons are disabled). */
    val busy: StateFlow<Set<String>> = _busy.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    fun messageShown() { _message.value = null }

    /** Re-reads disk state (file stat per pack) off the main thread. */
    fun refresh() { viewModelScope.launch(Dispatchers.IO) { repo.refresh() } }

    fun download(id: String) = repo.download(id)

    fun cancel(id: String) = repo.cancel(id)

    fun verify(id: String) = whileBusy(id) {
        _message.value = when (val s = repo.verify(id)) {
            is PackState.Installed -> "${title(id)}: all files verified"
            is PackState.Corrupt -> "${title(id)}: ${s.files.size} damaged file(s). Delete and fetch again."
            else -> "${title(id)}: not installed"
        }
    }

    fun delete(id: String) = whileBusy(id) { repo.delete(id) }

    /** [open] reads the zip the user picked; the pack id comes from its pack.json, not from [id]. */
    fun import(id: String, open: () -> InputStream) = whileBusy(id) {
        _message.value = importMessage(id, repo.import(open), ::title)
    }

    private fun title(id: String) = repo.manifest.pack(id)?.title ?: id

    companion object {
        /**
         * The notice after importing on row [rowId]. A zip of another pack still installs (it is
         * valid), but the notice says so plainly: the row the user tapped is still not installed.
         */
        fun importMessage(rowId: String, r: InstallResult, title: (String) -> String): String = when (r) {
            is InstallResult.Ok ->
                if (r.dir.name == rowId) "Imported ${title(rowId)}"
                else "That file was the ${title(r.dir.name)} pack, so that is what got installed. For ${title(rowId)}, import $rowId.zip."
            is InstallResult.Failed -> "Import failed (${r.reason}): ${r.detail}"
        }
    }

    private fun whileBusy(id: String, block: suspend () -> Unit) {
        if (id in _busy.value) return
        _busy.update { it + id }
        viewModelScope.launch {
            try { block() } finally { _busy.update { it - id } }
        }
    }
}
