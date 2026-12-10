package com.voicetwin.detector

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DetectorRoute(onBack: () -> Unit, onOpenModels: () -> Unit, vm: DetectorViewModel = hiltViewModel()) {
    val phase by vm.ui.collectAsStateWithLifecycle()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.check(uri.toString())
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Check a recording") },
                navigationIcon = { TextButton(onClick = onBack) { Text("Back") } },
            )
        },
    ) { pad ->
        DetectorContent(phase, onPick = { picker.launch(arrayOf("audio/*")) }, onOpenModels = onOpenModels, Modifier.fillMaxSize().padding(pad))
    }
}

@Composable
fun DetectorContent(phase: DetectPhase, onPick: () -> Unit, onOpenModels: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Pick an audio file to see whether VoiceTwin made it. The check runs on this phone.")
        when (phase) {
            DetectPhase.Checking -> {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text("Checking…")
            }
            is DetectPhase.Result -> Column(Modifier.testTag("result"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    when (phase.verdict) {
                        Verdict.VOICETWIN -> "AI-generated (VoiceTwin) likely"
                        Verdict.OTHER -> "A watermark was found, but not VoiceTwin's"
                        Verdict.NONE -> "No VoiceTwin watermark found"
                    },
                    style = MaterialTheme.typography.titleMedium,
                )
                Text("Watermark probability ${phase.percent} %", modifier = Modifier.testTag("probability"))
                if (phase.verdict == Verdict.NONE) {
                    Text("A missing watermark does not prove a recording is real.", style = MaterialTheme.typography.bodySmall)
                }
            }
            is DetectPhase.MissingModels -> {
                Text("Checking needs these model packs: ${phase.packIds.joinToString()}.", modifier = Modifier.testTag("missingPacks"))
                Button(onClick = onOpenModels, modifier = Modifier.testTag("setupModels")) { Text("Set up models") }
            }
            is DetectPhase.Failed -> Text(phase.message, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("failed"))
            DetectPhase.Idle -> Unit
        }
        if (phase != DetectPhase.Checking) {
            Button(onClick = onPick, modifier = Modifier.testTag("pick")) { Text("Choose audio file") }
        }
    }
}
