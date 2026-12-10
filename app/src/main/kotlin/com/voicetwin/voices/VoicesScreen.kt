package com.voicetwin.voices

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import android.content.ActivityNotFoundException
import android.content.Intent
import android.provider.Settings
import androidx.compose.ui.platform.LocalContext
import com.voicetwin.tts.ActiveVoice
import com.voicetwin.engine.api.Lang
import com.voicetwin.engine.api.VoiceProfile
import dagger.hilt.android.lifecycle.HiltViewModel
import java.text.DateFormat
import java.util.Date
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class VoicesViewModel @Inject constructor(private val repo: VoiceRepository, private val ttsVoice: ActiveVoice) : ViewModel() {
    val voices: StateFlow<List<VoiceProfile>> = repo.voices.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /** The voice Android's system TTS speaks with, if any. */
    val ttsActive: StateFlow<String?> = ttsVoice.changes

    fun delete(id: String) {
        if (ttsVoice.id == id) ttsVoice.set(null)
        viewModelScope.launch { repo.delete(id) }
    }

    fun useForSystemTts(id: String) = ttsVoice.set(id)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VoicesRoute(onBack: () -> Unit, onCreate: () -> Unit, onSpeak: (String) -> Unit, vm: VoicesViewModel = hiltViewModel()) {
    val voices by vm.voices.collectAsStateWithLifecycle()
    val ttsActive by vm.ttsActive.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val openTtsSettings = {
        try {
            context.startActivity(Intent("com.android.settings.TTS_SETTINGS"))
        } catch (e: ActivityNotFoundException) {
            context.startActivity(Intent(Settings.ACTION_SETTINGS))
        }
    }
    Scaffold(topBar = { TopAppBar(title = { Text("My voices") }, navigationIcon = { TextButton(onClick = onBack) { Text("Back") } }) }) { pad ->
        VoicesContent(voices, onCreate, vm::delete, Modifier.fillMaxSize().padding(pad), onSpeak, ttsActive, vm::useForSystemTts, openTtsSettings)
    }
}

@Composable
fun VoicesContent(
    voices: List<VoiceProfile>,
    onCreate: () -> Unit,
    onDelete: (String) -> Unit,
    modifier: Modifier = Modifier,
    onSpeak: (String) -> Unit = {},
    ttsActive: String? = null,
    onUseForTts: (String) -> Unit = {},
    onOpenTtsSettings: () -> Unit = {},
) {
    var confirm by remember { mutableStateOf<VoiceProfile?>(null) }
    LazyColumn(modifier, contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { Button(onCreate, Modifier.testTag("createVoice")) { Text("Create voice") } }
        if (voices.isEmpty()) item { Text("No voices yet. Create one by reading a short consent sentence in Hindi and English.") }
        if (ttsActive != null && voices.any { it.id == ttsActive }) item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    "Other apps can speak with this voice once VoiceTwin is the preferred engine in Android's " +
                        "text-to-speech settings. Its speech is watermarked too.",
                    style = MaterialTheme.typography.bodySmall,
                )
                TextButton(onOpenTtsSettings, Modifier.testTag("openTtsSettings")) { Text("Open text-to-speech settings") }
            }
        }
        items(voices, key = { it.id }) { v ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(v.name, style = MaterialTheme.typography.titleMedium)
                    Text(DateFormat.getDateInstance().format(Date(v.createdAt)), style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Lang.entries.filter { it in v.refs }.forEach { Chip(it.name) }
                        if (v.consentVerified) Chip("Consent verified", Modifier.testTag("consent:${v.id}"))
                        if (v.id == ttsActive) Chip("System TTS voice", Modifier.testTag("ttsActive:${v.id}"))
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button({ onSpeak(v.id) }, Modifier.testTag("speak:${v.id}")) { Text("Speak") }
                        if (v.id != ttsActive) TextButton({ onUseForTts(v.id) }, Modifier.testTag("tts:${v.id}")) { Text("Use for system TTS") }
                        TextButton({ confirm = v }, Modifier.testTag("delete:${v.id}")) { Text("Delete") }
                    }
                }
            }
        }
    }
    confirm?.let { v ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text("Delete ${v.name}?") },
            text = { Text("The recordings for this voice are deleted from your phone.") },
            confirmButton = { TextButton({ onDelete(v.id); confirm = null }, Modifier.testTag("confirmDelete")) { Text("Delete") } },
            dismissButton = { TextButton({ confirm = null }) { Text("Keep") } },
        )
    }
}

@Composable
private fun Chip(text: String, modifier: Modifier = Modifier) {
    Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = MaterialTheme.shapes.small, modifier = modifier) {
        Text(text, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp))
    }
}
