package com.voicetwin.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.voicetwin.asr.AsrFactory
import com.voicetwin.engine.api.Lang
import com.voicetwin.models.ModelRepository
import com.voicetwin.speak.Synthesizer
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/** One thing the app can do and the model packs it still needs ([missing] titles; empty = ready). */
data class SetupItem(val title: String, val missing: List<String>, val optional: Boolean = false) {
    val ready: Boolean get() = missing.isEmpty()
}

object Setup {
    /** What each feature needs, by pack id; [title] turns an id into what the Models screen calls it. */
    fun items(
        createVoice: List<String>, english: List<String>, hindi: List<String>, hindiHq: List<String>,
        title: (String) -> String = { it },
    ): List<SetupItem> = listOf(
        SetupItem("Record a voice", createVoice.map(title)),
        SetupItem("Speak English", english.map(title)),
        SetupItem("Speak Hindi", hindi.map(title)),
        SetupItem("High quality Hindi (optional)", hindiHq.map(title), optional = true),
    )

    /** The checklist shows only while something needed (not optional) is missing. */
    fun needsAttention(items: List<SetupItem>) = items.any { !it.optional && !it.ready }
}

/** Home's setup checklist, recomputed whenever packs change (download, import, delete). */
@HiltViewModel
class HomeViewModel @Inject constructor(asr: AsrFactory, synth: Synthesizer, models: ModelRepository) : ViewModel() {
    val setup: StateFlow<List<SetupItem>> = models.packs.map {
        Setup.items(
            createVoice = asr.missing(),
            english = synth.missingPacks(Lang.EN),
            hindi = synth.missingPacks(Lang.HI),
            hindiHq = synth.missingPacks(Lang.HI, highQuality = true),
            title = { id -> models.manifest.pack(id)?.title ?: id },
        )
    }.flowOn(Dispatchers.IO).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
}
