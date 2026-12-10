package com.voicetwin.speak

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle

interface SpeakActions {
    fun setText(t: String)
    fun setPreset(p: StepsPreset)
    fun setSpeed(s: Float)
    fun speak()
    fun cancel()
    fun openModels()
    fun dismiss()
    fun save()
    fun share()
    fun setHighQuality(on: Boolean)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SpeakRoute(onBack: () -> Unit, onOpenModels: () -> Unit, vm: SpeakViewModel = hiltViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { vm.cancel() }
    val context = LocalContext.current
    LaunchedEffect(vm) {
        vm.shares.collect { uri ->
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "audio/wav"
                putExtra(Intent.EXTRA_STREAM, Uri.parse(uri))
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(send, "Share AI-generated clip"))
        }
    }
    val actions = remember(vm) {
        object : SpeakActions {
            override fun setText(t: String) = vm.setText(t)
            override fun setPreset(p: StepsPreset) = vm.setPreset(p)
            override fun setSpeed(s: Float) = vm.setSpeed(s)
            override fun speak() = vm.speak()
            override fun cancel() = vm.cancel()
            override fun openModels() = onOpenModels()
            override fun dismiss() = vm.dismiss()
            override fun save() = vm.save()
            override fun share() = vm.share()
            override fun setHighQuality(on: Boolean) = vm.setHighQuality(on)
        }
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(ui.voice?.name ?: "Speak") },
                navigationIcon = { TextButton(onClick = { vm.cancel(); onBack() }) { Text("Back") } },
            )
        },
    ) { pad -> SpeakContent(ui, actions, Modifier.fillMaxSize().padding(pad)) }
}

@Composable
fun SpeakContent(ui: SpeakUi, a: SpeakActions, modifier: Modifier = Modifier) {
    Column(
        modifier.verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        when (val p = ui.phase) {
            SpeakPhase.Loading -> LinearProgressIndicator(Modifier.fillMaxWidth())
            SpeakPhase.NoVoice -> Text("This voice no longer exists.")
            else -> {
                val speaking = p is SpeakPhase.Speaking
                OutlinedTextField(
                    value = ui.text,
                    onValueChange = a::setText,
                    label = { Text("Type Hindi or English") },
                    enabled = !speaking,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 140.dp).testTag("text"),
                )
                Text("Quality", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StepsPreset.entries.forEach { preset ->
                        FilterChip(
                            selected = ui.preset == preset,
                            onClick = { a.setPreset(preset) },
                            label = { Text("${preset.label} (${preset.steps})") },
                            enabled = !speaking,
                            modifier = Modifier.testTag("preset:${preset.name}"),
                        )
                    }
                }
                if (ui.preset == null) {
                    Text(
                        if (ui.highQuality) "Default: Fast for English, Quality for Hindi." else "Default: Fast for English, Balanced for Hindi.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Switch(
                        checked = ui.highQuality,
                        onCheckedChange = a::setHighQuality,
                        enabled = !speaking,
                        modifier = Modifier.testTag("hq"),
                    )
                    Column {
                        Text("High quality Hindi (slow)")
                        Text("IndicF5: richer Hindi, many times slower. Needs its imported pack.", style = MaterialTheme.typography.bodySmall)
                    }
                }
                Text("Speed ${"%.1f".format(ui.speed)}×", style = MaterialTheme.typography.labelLarge)
                Slider(
                    value = ui.speed,
                    onValueChange = a::setSpeed,
                    valueRange = SpeakViewModel.MIN_SPEED..SpeakViewModel.MAX_SPEED,
                    steps = 5,
                    enabled = !speaking,
                    modifier = Modifier.testTag("speed"),
                )
                ui.message?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("message")) }
                ui.info?.let { Text(it, modifier = Modifier.testTag("info")) }
                when (p) {
                    is SpeakPhase.Speaking -> {
                        LinearProgressIndicator(Modifier.fillMaxWidth().testTag("progress"))
                        Text(if (p.sentence == 0) "Preparing the first sentence…" else "Speaking sentence ${p.sentence} of ${p.count}")
                        OutlinedButton(onClick = a::cancel, modifier = Modifier.testTag("cancel")) { Text("Cancel") }
                    }
                    is SpeakPhase.MissingModels -> {
                        Text("Speaking needs these model packs: ${p.packIds.joinToString()}.", modifier = Modifier.testTag("missingPacks"))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = a::openModels, modifier = Modifier.testTag("setupModels")) { Text("Set up models") }
                            TextButton(onClick = a::dismiss) { Text("Close") }
                        }
                    }
                    is SpeakPhase.Failed -> {
                        Text(p.message, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("failed"))
                        TextButton(onClick = a::dismiss) { Text("OK") }
                    }
                    else -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = a::speak, enabled = ui.text.isNotBlank(), modifier = Modifier.testTag("speak")) { Text("Speak") }
                        if (ui.canSave) {
                            OutlinedButton(onClick = a::save, modifier = Modifier.testTag("save")) { Text("Save") }
                            OutlinedButton(onClick = a::share, modifier = Modifier.testTag("share")) { Text("Share") }
                        }
                    }
                }
                Text(
                    "Generated speech is AI-made and carries an inaudible VoiceTwin watermark. Only use voices you have consent for.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}
