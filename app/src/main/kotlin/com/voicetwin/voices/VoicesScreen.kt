package com.voicetwin.voices

import com.voicetwin.ui.theme.BackButton
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import com.voicetwin.ui.orb.VoiceOrb
import com.voicetwin.ui.theme.Twin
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
fun VoicesRoute(
    onBack: () -> Unit,
    onCreate: () -> Unit,
    onSpeak: (String) -> Unit,
    onRetake: (voiceId: String, lang: Lang) -> Unit = { _, _ -> },
    vm: VoicesViewModel = hiltViewModel(),
) {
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
    Scaffold(topBar = { TopAppBar(title = { Text("My voices") }, navigationIcon = { BackButton(onBack) }) }) { pad ->
        VoicesContent(voices, onCreate, vm::delete, Modifier.fillMaxSize().padding(pad), onSpeak, ttsActive, vm::useForSystemTts, openTtsSettings, onRetake)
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
    onRetake: (voiceId: String, lang: Lang) -> Unit = { _, _ -> },
) {
    var confirm by remember { mutableStateOf<VoiceProfile?>(null) }
    LazyColumn(modifier, contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (voices.isEmpty()) item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                VoiceOrb(Modifier.fillMaxWidth().height(200.dp))
                Text("No voices yet", style = MaterialTheme.typography.headlineSmall)
                Text("Create one by reading a short consent sentence in Hindi and English.", color = Twin.Mist)
            }
        }
        item {
            Button(
                onCreate,
                Modifier.fillMaxWidth().height(56.dp).testTag("createVoice"),
                shape = RoundedCornerShape(28.dp),
            ) { Text("Create voice", style = MaterialTheme.typography.titleMedium) }
        }
        if (ttsActive != null && voices.any { it.id == ttsActive }) item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    "Other apps can speak with this voice once VoiceTwin is the preferred engine in Android's " +
                        "text-to-speech settings. Its speech is watermarked too.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Twin.Mist,
                )
                TextButton(onOpenTtsSettings, Modifier.testTag("openTtsSettings")) { Text("Open text-to-speech settings") }
            }
        }
        items(voices, key = { it.id }) { v ->
            Column(
                Modifier.animateItem().fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Twin.Deck).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    val langs = Lang.entries.filter { it in v.refs }
                    VoiceOrb(Modifier.size(64.dp), color = { langs.singleOrNull()?.let(Twin::of) })
                    Column(Modifier.weight(1f)) {
                        Text(v.name, style = MaterialTheme.typography.headlineSmall)
                        Text(DateFormat.getDateInstance().format(Date(v.createdAt)), style = MaterialTheme.typography.bodySmall, color = Twin.Mist)
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Lang.entries.filter { it in v.refs }.forEach { Chip(if (it == Lang.HI) "Hindi" else "English", Twin.of(it)) }
                    if (v.consentVerified) Chip("Consent verified", Twin.Paper, Modifier.testTag("consent:${v.id}"))
                    if (v.id == ttsActive) Chip("System TTS voice", Twin.Paper, Modifier.testTag("ttsActive:${v.id}"))
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Button({ onSpeak(v.id) }, Modifier.testTag("speak:${v.id}"), shape = RoundedCornerShape(24.dp)) { Text("Speak") }
                    if (v.id != ttsActive) TextButton({ onUseForTts(v.id) }, Modifier.testTag("tts:${v.id}")) { Text("Use for system TTS") }
                    TextButton({ confirm = v }, Modifier.testTag("delete:${v.id}")) { Text("Delete", color = Twin.Rose) }
                }
                // Re-record one language without redoing the whole voice (the new take must match this speaker).
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Lang.entries.filter { it in v.refs }.forEach { l ->
                        TextButton({ onRetake(v.id, l) }, Modifier.testTag("retake:${v.id}:${l.name}")) {
                            Text("Record ${if (l == Lang.HI) "Hindi" else "English"} again", color = Twin.Mist)
                        }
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
private fun Chip(text: String, tint: androidx.compose.ui.graphics.Color, modifier: Modifier = Modifier) {
    Surface(color = tint.copy(alpha = 0.14f), shape = RoundedCornerShape(50), modifier = modifier) {
        Text(text, style = MaterialTheme.typography.labelMedium, color = tint, modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp))
    }
}
