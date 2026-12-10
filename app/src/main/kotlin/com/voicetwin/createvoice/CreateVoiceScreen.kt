package com.voicetwin.createvoice

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.voicetwin.engine.api.Lang

interface CreateVoiceActions {
    fun start()
    fun stop()
    fun retry()
    fun editRefText(text: String)
    fun play()
    fun accept()
    fun setName(name: String)
    fun save()
    fun openModels()
    fun openSettings()
}

fun RejectReason.message(): String = when (this) {
    RejectReason.NO_SPEECH -> "We couldn't hear any speech."
    RejectReason.CLIPPING -> "Too loud — move the phone a little further away."
    RejectReason.TOO_QUIET -> "Too quiet — speak up or move closer."
    RejectReason.TOO_NOISY -> "Too much background noise — find a quieter place."
    RejectReason.TOO_SHORT -> "Keep talking for at least 6 seconds."
    RejectReason.CONSENT_MISMATCH -> "The consent sentence didn't match — read it exactly, first."
    RejectReason.SPEAKER_MISMATCH -> "This doesn't sound like the same person as the Hindi take."
}

private fun Lang.label() = if (this == Lang.HI) "Hindi" else "English"
private fun Lang.step() = if (this == Lang.HI) "Take 1 of 2 — Hindi" else "Take 2 of 2 — English"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreateVoiceRoute(onBack: () -> Unit, onSaved: () -> Unit, onOpenModels: () -> Unit, vm: CreateVoiceViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var micDenied by rememberSaveable { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        micDenied = !granted
        if (granted) vm.start()
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { vm.cancelRecording() }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { if (vm.state.value is CreateVoiceState.MissingModels) vm.recheckModels() }
    LaunchedEffect(state) { if (state is CreateVoiceState.Saved) onSaved() }

    val actions = remember(vm) {
        object : CreateVoiceActions {
            override fun start() {
                if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                    micDenied = false
                    vm.start()
                } else {
                    permission.launch(Manifest.permission.RECORD_AUDIO)
                }
            }
            override fun stop() = vm.stop()
            override fun retry() = vm.retry()
            override fun editRefText(text: String) = vm.editRefText(text)
            override fun play() = vm.playTake()
            override fun accept() = vm.accept()
            override fun setName(name: String) = vm.setName(name)
            override fun save() = vm.save()
            override fun openModels() = onOpenModels()
            override fun openSettings() {
                context.startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
        }
    }
    Scaffold(
        topBar = { TopAppBar(title = { Text("Create voice") }, navigationIcon = { TextButton(onClick = onBack) { Text("Back") } }) },
    ) { pad ->
        CreateVoiceContent(state, micDenied, actions, Modifier.fillMaxSize().padding(pad))
    }
}

@Composable
fun CreateVoiceContent(state: CreateVoiceState, micDenied: Boolean, actions: CreateVoiceActions, modifier: Modifier = Modifier) {
    Column(
        modifier.verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        when (state) {
            CreateVoiceState.Checking, CreateVoiceState.Saving -> CircularProgressIndicator()
            is CreateVoiceState.MissingModels -> {
                Text("Some models are not installed yet", style = MaterialTheme.typography.titleMedium)
                Text("Create Voice needs: ${state.packIds.joinToString()}.", Modifier.testTag("missingPacks"))
                Button(actions::openModels, Modifier.testTag("setupModels")) { Text("Set up models") }
            }
            is CreateVoiceState.Ready -> {
                Text(state.lang.step(), style = MaterialTheme.typography.titleMedium)
                Text(
                    "Read the sentence below out loud first. Then keep talking naturally in ${state.lang.label()} " +
                        "for a few more seconds — 6 to 12 seconds in total. Find a quiet place.",
                )
                SentenceCard(state.sentence)
                if (micDenied) {
                    Text(
                        "VoiceTwin needs the microphone to record your voice. The recording stays on this phone.",
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.testTag("micDenied"),
                    )
                    OutlinedButton(actions::openSettings, Modifier.testTag("openSettings")) { Text("Open settings") }
                }
                Button(actions::start, Modifier.testTag("startRecording")) { Text("Start recording") }
            }
            is CreateVoiceState.Recording -> {
                Text(state.lang.step(), style = MaterialTheme.typography.titleMedium)
                SentenceCard(state.sentence)
                val level = ((state.dbfs + 60f) / 60f).coerceIn(0f, 1f)
                LinearProgressIndicator(progress = { level }, modifier = Modifier.fillMaxWidth().testTag("level"))
                Text("Recording… ${state.elapsedMs / 1000} s (6–12 s)")
                Button(
                    actions::stop,
                    Modifier.testTag("stopRecording"),
                    enabled = state.elapsedMs >= CreateVoiceViewModel.MIN_MS,
                ) { Text("Stop") }
            }
            is CreateVoiceState.Processing -> {
                Text("Checking your ${state.lang.label()} take…", style = MaterialTheme.typography.titleMedium)
                Text("Trimming silence, transcribing and checking the consent sentence. This stays on your phone.")
                CircularProgressIndicator()
            }
            is CreateVoiceState.Rejected -> {
                Text("Let's try that again", style = MaterialTheme.typography.titleMedium)
                state.reasons.forEach { Text("• ${it.message()}") }
                state.transcript?.let { Text("We heard: “$it”", style = MaterialTheme.typography.bodySmall) }
                Button(actions::retry, Modifier.testTag("retry")) { Text("Try again") }
            }
            is CreateVoiceState.Review -> {
                Text("${state.lang.step()} — sounds good", style = MaterialTheme.typography.titleMedium)
                Text("Check the text matches exactly what you said. The voice engine uses it as the reference transcript.")
                OutlinedTextField(
                    value = state.refText,
                    onValueChange = actions::editRefText,
                    label = { Text("What you said") },
                    modifier = Modifier.fillMaxWidth().testTag("refText"),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(actions::play, Modifier.testTag("play")) { Text("Play") }
                    OutlinedButton(actions::retry, Modifier.testTag("redo")) { Text("Record again") }
                    Button(actions::accept, Modifier.testTag("accept"), enabled = state.refText.isNotBlank()) { Text("Use this take") }
                }
            }
            is CreateVoiceState.Naming -> {
                Text("Name this voice", style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(
                    value = state.name,
                    onValueChange = actions::setName,
                    label = { Text("Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("name"),
                )
                Button(actions::save, Modifier.testTag("save"), enabled = state.name.isNotBlank()) { Text("Save voice") }
            }
            is CreateVoiceState.Saved -> Text("Saved.")
            is CreateVoiceState.Failed -> {
                Text(state.message, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("failed"))
                Button(actions::retry, Modifier.testTag("retry")) { Text("Try again") }
            }
        }
    }
}

@Composable
private fun SentenceCard(sentence: String) {
    Card(Modifier.fillMaxWidth()) {
        Text(sentence, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(16.dp).testTag("sentence"))
    }
}
