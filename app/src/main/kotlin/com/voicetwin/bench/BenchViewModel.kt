package com.voicetwin.bench

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.voicetwin.engine.api.Lang
import com.voicetwin.engine.api.VoiceProfile
import com.voicetwin.speak.VoiceSource
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** [voices] is null while loading; an empty list means "create a voice first". */
data class BenchUi(
    val voices: List<VoiceProfile>? = null,
    val selected: String? = null,
    val running: Boolean = false,
    val total: Int = 0,
    val rows: List<BenchResult> = emptyList(),
    val message: String? = null,
) {
    val canRun: Boolean get() = !running && selected != null
    val canExport: Boolean get() = !running && rows.isNotEmpty()
}

/** Writes a run's CSV and JSON and returns shareable content:// URIs. */
interface BenchExporter {
    suspend fun export(device: Map<String, String>, rows: List<BenchResult>): List<String>
}

/** Describes the device for the report (model, SoC, RAM, ABI…). */
fun interface DeviceInfo {
    fun describe(): Map<String, String>
}

@HiltViewModel
class BenchViewModel @Inject constructor(
    voices: VoiceSource,
    private val env: BenchEnv,
    private val exporter: BenchExporter,
    private val device: DeviceInfo,
    private val cases: @JvmSuppressWildcards List<BenchCase>,
) : ViewModel() {
    private val _ui = MutableStateFlow(BenchUi())
    val ui: StateFlow<BenchUi> = _ui.asStateFlow()
    private var job: Job? = null
    private val shareChannel = Channel<List<String>>(Channel.BUFFERED)

    /** One-shot sets of content:// URIs (CSV, JSON) for the share sheet. */
    val shares: Flow<List<String>> = shareChannel.receiveAsFlow()

    init {
        viewModelScope.launch {
            voices.voices().collect { list ->
                _ui.update { u ->
                    val keep = u.selected?.takeIf { id -> list.any { it.id == id } }
                    u.copy(voices = list, selected = keep ?: list.firstOrNull()?.id)
                }
            }
        }
    }

    fun select(id: String) = _ui.update { if (it.running) it else it.copy(selected = id) }

    /** Runs every case with the selected voice's engine prompts (what Speak clones from). */
    fun run() {
        val u = _ui.value
        if (!u.canRun) return
        val voice = u.voices?.firstOrNull { it.id == u.selected } ?: return
        val refs = Lang.entries.mapNotNull { l -> voice.promptFor(l)?.let { l to it } }.toMap()
        _ui.update { it.copy(running = true, total = cases.size, rows = emptyList(), message = null) }
        job = viewModelScope.launch {
            try {
                BenchRunner(env).run(cases, refs).collect { r -> _ui.update { it.copy(rows = it.rows + r) } }
                _ui.update { it.copy(message = "Benchmark finished.") }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(message = "Benchmark failed.") }
            } finally {
                _ui.update { it.copy(running = false) }
            }
        }
    }

    /** Stops the run; finished rows are kept and can still be exported. */
    fun cancel() {
        if (!_ui.value.running) return
        job?.cancel()
        _ui.update { it.copy(running = false, message = "Benchmark stopped.") }
    }

    fun export() {
        val rows = _ui.value.rows
        if (rows.isEmpty()) return
        viewModelScope.launch {
            try {
                shareChannel.send(exporter.export(device.describe(), rows))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(message = "Could not export the results.") }
            }
        }
    }
}
