package com.voicetwin.ui.models

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.voicetwin.models.PackEntry
import com.voicetwin.models.PackState
import java.util.Locale

interface ModelsActions {
    fun download(id: String)
    fun import(id: String)
    fun cancel(id: String)
    fun verify(id: String)
    fun delete(id: String)
}

private val GROUPS = listOf(
    "en" to "English",
    "hi" to "Hindi",
    "shared" to "Shared",
    "asr" to "Speech recognition",
    "safety" to "Safety",
)

internal fun formatMb(bytes: Long): String = String.format(Locale.ROOT, "%.1f MB", bytes / 1_000_000.0)

/** Stateless model-setup list: packs grouped by engine, a state chip and actions per row, disk-usage footer. */
@Composable
fun ModelsScreen(
    rows: List<Pair<PackEntry, PackState>>,
    actions: ModelsActions,
    modifier: Modifier = Modifier,
    busy: Set<String> = emptySet(),
) {
    var confirmDelete by remember { mutableStateOf<PackEntry?>(null) }
    val known = GROUPS.map { it.first }.toSet()
    val groups = GROUPS + rows.map { it.first.engine }.filter { it !in known }.distinct().map { it to it }
    val used = rows.sumOf { (it.second as? PackState.Installed)?.bytes ?: 0L }

    LazyColumn(
        modifier = modifier,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        for ((engine, label) in groups) {
            val inGroup = rows.filter { it.first.engine == engine }
            if (inGroup.isEmpty()) continue
            item(key = "h:$engine") {
                Text(label, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
            }
            items(inGroup, key = { it.first.id }) { (entry, state) ->
                PackRow(entry, state, actions, entry.id in busy, onDelete = { confirmDelete = entry })
            }
        }
        item(key = "footer") {
            Text(
                "Models on this phone: ${formatMb(used)}",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(top = 12.dp).testTag("diskUsage"),
            )
        }
    }

    confirmDelete?.let { entry ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("Delete ${entry.title}?") },
            text = {
                Text(
                    if (entry.importOnly) "You will need the pack file again to re-import it."
                    else "It will need to be downloaded again (${formatMb(entry.totalBytes)})."
                )
            },
            confirmButton = {
                TextButton(onClick = { actions.delete(entry.id); confirmDelete = null }, Modifier.testTag("confirmDelete")) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = null }, Modifier.testTag("dismissDelete")) { Text("Keep") }
            },
        )
    }
}

@Composable
private fun PackRow(entry: PackEntry, state: PackState, actions: ModelsActions, busy: Boolean, onDelete: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(entry.title, style = MaterialTheme.typography.bodyLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Chip(formatMb(entry.totalBytes))
                Chip(stateLabel(state), Modifier.testTag("state:${entry.id}"))
                if (entry.nonCommercial) {
                    Chip("Non-commercial", Modifier.testTag("nc:${entry.id}"), MaterialTheme.colorScheme.errorContainer)
                }
                if (entry.gated) Chip("Gated")
            }
            when (state) {
                is PackState.Downloading -> {
                    val frac = if (state.total > 0) (state.done.toFloat() / state.total).coerceIn(0f, 1f) else 0f
                    LinearProgressIndicator(progress = { frac }, modifier = Modifier.fillMaxWidth().testTag("progress:${entry.id}"))
                    Text(
                        if (state.total > 0) "${formatMb(state.done)} of ${formatMb(state.total)}" else "Starting…",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                is PackState.Installing -> LinearProgressIndicator(Modifier.fillMaxWidth().testTag("progress:${entry.id}"))
                is PackState.Failed -> Text("Failed: ${state.reason}. ${state.detail}", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                is PackState.Corrupt -> Text("Damaged files: ${state.files.joinToString()}", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                else -> Unit
            }
            if (entry.importOnly && state !is PackState.Installed) {
                Text(
                    "Gated weights are not downloaded by the app. Build the pack on your PC (tools/make_pack.py) and import the zip.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                val canFetch = state is PackState.NotInstalled || state is PackState.Failed || state is PackState.Corrupt
                if (canFetch && entry.importOnly) {
                    Button({ actions.import(entry.id) }, Modifier.testTag("import:${entry.id}"), enabled = !busy) { Text("Import ${entry.id}.zip…") }
                }
                if (canFetch && !entry.importOnly) {
                    Button({ actions.download(entry.id) }, Modifier.testTag("download:${entry.id}"), enabled = !busy) {
                        Text(if (state is PackState.NotInstalled) "Download" else "Retry")
                    }
                }
                if (state is PackState.Queued || state is PackState.Downloading) {
                    OutlinedButton({ actions.cancel(entry.id) }, Modifier.testTag("cancel:${entry.id}")) { Text("Cancel") }
                }
                if (state is PackState.Installed || state is PackState.Corrupt) {
                    OutlinedButton({ actions.verify(entry.id) }, Modifier.testTag("verify:${entry.id}"), enabled = !busy) {
                        Text(if (busy) "Checking…" else "Verify")
                    }
                    TextButton(onDelete, Modifier.testTag("delete:${entry.id}"), enabled = !busy) { Text("Delete") }
                }
            }
        }
    }
}

@Composable
private fun Chip(text: String, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.secondaryContainer) {
    Surface(color = color, shape = MaterialTheme.shapes.small, modifier = modifier) {
        Text(text, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp))
    }
}

private fun stateLabel(s: PackState): String = when (s) {
    PackState.NotInstalled -> "Not installed"
    PackState.Queued -> "Queued"
    is PackState.Downloading -> "Downloading"
    PackState.Installing -> "Installing"
    is PackState.Installed -> "Installed"
    is PackState.Corrupt -> "Damaged"
    is PackState.Failed -> "Failed"
}
