package com.voicetwin.ui.licenses

import com.voicetwin.ui.theme.BackButton
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import com.voicetwin.models.Manifest
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

@HiltViewModel
class LicensesViewModel @Inject constructor(val manifest: Manifest) : ViewModel()

data class LicenseItem(val name: String, val license: String, val url: String, val nonCommercial: Boolean)

/** Libraries compiled into the app (model weights come from the manifest). */
private val LIBRARIES = listOf(
    LicenseItem("sherpa-onnx", "Apache-2.0", "https://github.com/k2-fsa/sherpa-onnx/blob/master/LICENSE", false),
    LicenseItem("ONNX Runtime", "MIT", "https://github.com/microsoft/onnxruntime/blob/main/LICENSE", false),
    LicenseItem("OkHttp", "Apache-2.0", "https://github.com/square/okhttp/blob/master/LICENSE.txt", false),
    LicenseItem("Apache Commons Compress", "Apache-2.0", "https://www.apache.org/licenses/LICENSE-2.0", false),
    LicenseItem("AndroidX, Jetpack Compose, Hilt, Kotlin", "Apache-2.0", "https://www.apache.org/licenses/LICENSE-2.0", false),
    LicenseItem("Mukta typeface (Ek Type)", "SIL OFL 1.1", "https://github.com/google/fonts/blob/main/ofl/mukta/OFL.txt", false),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LicensesRoute(onBack: () -> Unit, vm: LicensesViewModel = hiltViewModel()) {
    val models = vm.manifest.packs.map { LicenseItem(it.title, it.license, it.licenseUrl, it.nonCommercial) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Licenses") },
                navigationIcon = { BackButton(onBack) },
            )
        },
    ) { pad ->
        LicensesScreen(models, LIBRARIES, Modifier.fillMaxSize().padding(pad))
    }
}

@Composable
fun LicensesScreen(models: List<LicenseItem>, libraries: List<LicenseItem>, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    // Opens the system browser via ACTION_VIEW: the app itself makes no network request here.
    val open: (String) -> Unit = { url ->
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: ActivityNotFoundException) {
        }
    }
    LazyColumn(modifier, contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Text(
                "Some voice models are licensed for non-commercial use only. VoiceTwin is a research and education " +
                    "project; do not use voices made with those models commercially.",
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        item { Text("Models", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp)) }
        items(models) { LicenseCard(it, open) }
        item { Text("Libraries", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp)) }
        items(libraries) { LicenseCard(it, open) }
    }
}

@Composable
private fun LicenseCard(item: LicenseItem, open: (String) -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(item.name, style = MaterialTheme.typography.bodyLarge)
            Text(item.license, style = MaterialTheme.typography.bodyMedium)
            if (item.nonCommercial) {
                Surface(color = MaterialTheme.colorScheme.errorContainer, shape = MaterialTheme.shapes.small, modifier = Modifier.testTag("nc-license")) {
                    Text("Non-commercial", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp))
                }
            }
            TextButton(onClick = { open(item.url) }) { Text("View licence") }
        }
    }
}
