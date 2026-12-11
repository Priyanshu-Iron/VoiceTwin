package com.voicetwin.bench

import com.voicetwin.ui.theme.BackButton
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.util.Locale

interface BenchActions {
    fun select(id: String)
    fun run()
    fun cancel()
    fun export()
    fun createVoice()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BenchRoute(onBack: () -> Unit, onCreateVoice: () -> Unit, vm: BenchViewModel = hiltViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LaunchedEffect(vm) {
        vm.shares.collect { uris ->
            val send = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = "text/*"
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris.map(Uri::parse)))
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(send, "Share benchmark results"))
        }
    }
    // A long run (IndicF5) must not be cut short by the screen going to sleep.
    val view = LocalView.current
    DisposableEffect(ui.running) {
        view.keepScreenOn = ui.running
        onDispose { view.keepScreenOn = false }
    }
    val actions = object : BenchActions {
        override fun select(id: String) = vm.select(id)
        override fun run() = vm.run()
        override fun cancel() = vm.cancel()
        override fun export() = vm.export()
        override fun createVoice() = onCreateVoice()
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Benchmarks") },
                navigationIcon = { BackButton(onBack) },
            )
        },
    ) { pad -> BenchContent(ui, actions, Modifier.fillMaxSize().padding(pad)) }
}

@Composable
fun BenchContent(ui: BenchUi, a: BenchActions, modifier: Modifier = Modifier) {
    Column(modifier.padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val voices = ui.voices
        when {
            voices == null -> CircularProgressIndicator()
            voices.isEmpty() -> {
                Text("Create a voice first to run benchmarks.")
                Button(onClick = a::createVoice, modifier = Modifier.testTag("createVoice")) { Text("Create a voice") }
            }
            else -> {
                Text(
                    "Measures load time, time to first audio, real-time factor, peak memory and speaker similarity for " +
                        "English (4 and 8 steps), Hindi (8 and 16) and High quality Hindi (8 and 16) with this voice. " +
                        "High quality Hindi can take several minutes; keep the app open.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (v in voices) {
                        FilterChip(
                            selected = v.id == ui.selected,
                            onClick = { a.select(v.id) },
                            label = { Text(v.name) },
                            enabled = !ui.running,
                            modifier = Modifier.testTag("voice:${v.id}"),
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (ui.running) {
                        Button(onClick = a::cancel, modifier = Modifier.testTag("stopBench")) { Text("Stop") }
                    } else {
                        Button(onClick = a::run, enabled = ui.canRun, modifier = Modifier.testTag("run")) { Text("Run benchmark") }
                    }
                    OutlinedButton(onClick = a::export, enabled = ui.canExport, modifier = Modifier.testTag("export")) { Text("Export") }
                }
                if (ui.running) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text("Running case ${minOf(ui.rows.size + 1, ui.total)} of ${ui.total}…")
                }
                ui.message?.let { Text(it, modifier = Modifier.testTag("benchMessage")) }
                for (r in ui.rows) ResultCard(r)
            }
        }
    }
}

@Composable
private fun ResultCard(r: BenchResult) {
    Card(Modifier.fillMaxWidth().testTag("row:${r.case.engineId}:${r.case.steps}")) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("${engineName(r.case.engineId)} · ${r.case.steps} steps", style = MaterialTheme.typography.titleSmall)
            when (r.status) {
                "ok" -> {
                    Text("RTF ${f2(r.rtf)} · first audio ${f2(r.firstAudioMs / 1000.0)} s · load ${f2(r.coldLoadMs / 1000.0)} s")
                    val sim = if (r.similarity.isNaN()) "n/a" else f2(r.similarity)
                    Text("Peak RAM ${r.peakRssMb.toInt()} MB${if (r.rssReset) "" else " (process peak)"} · similarity $sim")
                }
                "skipped" -> Text("Skipped: ${r.note}")
                else -> Text("Failed: ${r.note}", color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

private fun engineName(id: String) = when (id) {
    "zipvoice-en" -> "English (ZipVoice)"
    "dhvaani-hi" -> "Hindi (DhVaani)"
    "indicf5-hi" -> "High quality Hindi (IndicF5)"
    else -> id
}

private fun f2(x: Double) = String.format(Locale.ROOT, "%.2f", x)
