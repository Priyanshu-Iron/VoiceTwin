package com.voicetwin.ui.models

import com.voicetwin.ui.theme.BackButton
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.io.FileNotFoundException

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModelsRoute(onBack: () -> Unit, onLicenses: () -> Unit, vm: ModelsViewModel = hiltViewModel()) {
    val rows by vm.packs.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val resolver = LocalContext.current.applicationContext.contentResolver
    var importFor by rememberSaveable { mutableStateOf<String?>(null) }

    // Storage Access Framework picker: the app never needs storage permissions.
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val id = importFor
        importFor = null
        if (uri != null && id != null) {
            vm.import(id) { resolver.openInputStream(uri) ?: throw FileNotFoundException(uri.toString()) }
        }
    }

    LaunchedEffect(Unit) { vm.refresh() }
    LaunchedEffect(message) {
        message?.let { snackbar.showSnackbar(it); vm.messageShown() }
    }

    val actions = remember(vm) {
        object : ModelsActions {
            override fun download(id: String) = vm.download(id)
            override fun import(id: String) {
                importFor = id
                picker.launch(arrayOf("application/zip", "application/x-zip-compressed"))
            }
            override fun cancel(id: String) = vm.cancel(id)
            override fun verify(id: String) = vm.verify(id)
            override fun delete(id: String) = vm.delete(id)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Models") },
                navigationIcon = { BackButton(onBack) },
                actions = { TextButton(onClick = onLicenses) { Text("Licenses") } },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { pad ->
        ModelsScreen(rows = rows, actions = actions, busy = busy, modifier = Modifier.fillMaxSize().padding(pad))
    }
}
