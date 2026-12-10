package com.voicetwin.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.voicetwin.bench.BenchRoute
import com.voicetwin.createvoice.CreateVoiceRoute
import com.voicetwin.detector.DetectorRoute
import com.voicetwin.speak.SpeakRoute
import com.voicetwin.ui.licenses.LicensesRoute
import com.voicetwin.voices.VoicesRoute
import com.voicetwin.ui.models.ModelsRoute

object Routes {
    const val ONBOARDING = "onboarding"
    const val MODELS = "models"
    const val LICENSES = "licenses"
    const val VOICES = "voices"
    const val CREATE_VOICE = "create_voice"
    const val SPEAK = "speak/{voiceId}"
    const val DETECTOR = "detector"
    const val BENCH = "bench"
    fun speak(voiceId: String) = "speak/$voiceId"
}

@Composable
fun VoiceTwinNavHost() {
    val nav = rememberNavController()
    NavHost(navController = nav, startDestination = Routes.ONBOARDING) {
        composable(Routes.ONBOARDING) {
            Placeholder("VoiceTwin", "Offline voice cloning. Nothing leaves your phone.") {
                Button(onClick = { nav.navigate(Routes.VOICES) }) { Text("My voices") }
                Button(onClick = { nav.navigate(Routes.DETECTOR) }) { Text("Check a recording") }
                Button(onClick = { nav.navigate(Routes.MODELS) }) { Text("Set up models") }
                Button(onClick = { nav.navigate(Routes.BENCH) }) { Text("Benchmarks") }
                Button(onClick = { nav.navigate(Routes.LICENSES) }) { Text("Licenses") }
            }
        }
        composable(Routes.MODELS) {
            ModelsRoute(onBack = { nav.popBackStack() }, onLicenses = { nav.navigate(Routes.LICENSES) })
        }
        composable(Routes.LICENSES) { LicensesRoute(onBack = { nav.popBackStack() }) }
        composable(Routes.VOICES) {
            VoicesRoute(
                onBack = { nav.popBackStack() },
                onCreate = { nav.navigate(Routes.CREATE_VOICE) },
                onSpeak = { id -> nav.navigate(Routes.speak(id)) },
            )
        }
        composable(Routes.CREATE_VOICE) {
            CreateVoiceRoute(
                onBack = { nav.popBackStack() },
                onSaved = { nav.popBackStack(Routes.VOICES, inclusive = false) },
                onOpenModels = { nav.navigate(Routes.MODELS) },
            )
        }
        composable(Routes.DETECTOR) {
            DetectorRoute(onBack = { nav.popBackStack() }, onOpenModels = { nav.navigate(Routes.MODELS) })
        }
        composable(Routes.BENCH) {
            BenchRoute(onBack = { nav.popBackStack() }, onCreateVoice = { nav.navigate(Routes.VOICES) })
        }
        composable(Routes.SPEAK) {
            SpeakRoute(onBack = { nav.popBackStack() }, onOpenModels = { nav.navigate(Routes.MODELS) })
        }
    }
}

@Composable
private fun Placeholder(title: String, body: String, actions: @Composable () -> Unit) {
    Scaffold { pad ->
        Column(
            Modifier.fillMaxSize().padding(pad).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(title, style = MaterialTheme.typography.headlineMedium)
            Text(body, style = MaterialTheme.typography.bodyLarge)
            actions()
        }
    }
}
