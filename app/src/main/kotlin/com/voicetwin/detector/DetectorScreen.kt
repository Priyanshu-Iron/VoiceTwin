package com.voicetwin.detector

import com.voicetwin.ui.theme.BackButton
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import com.voicetwin.ui.orb.LiveOrb
import com.voicetwin.ui.theme.Twin
import kotlin.math.roundToInt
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
                navigationIcon = { BackButton(onBack) },
            )
        },
    ) { pad ->
        DetectorContent(phase, onPick = { picker.launch(arrayOf("audio/*")) }, onOpenModels = onOpenModels, Modifier.fillMaxSize().padding(pad))
    }
}

@Composable
fun DetectorContent(phase: DetectPhase, onPick: () -> Unit, onOpenModels: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp).animateContentSize(tween(260)),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("Pick an audio file to see whether VoiceTwin made it. The check runs on this phone.", color = Twin.Mist)
        when (phase) {
            DetectPhase.Checking -> {
                LiveOrb(Modifier.fillMaxWidth().height(220.dp), color = Twin.Mist, level = 0.15f)
                Text("Checking…", style = MaterialTheme.typography.headlineSmall)
            }
            is DetectPhase.Result -> Column(Modifier.testTag("result"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val tint = when (phase.verdict) {
                    Verdict.VOICETWIN -> Twin.Rose
                    Verdict.OTHER -> Twin.Marigold
                    Verdict.NONE -> Twin.Lagoon
                }
                Gauge(phase.percent / 100f, tint, Modifier.fillMaxWidth().height(220.dp))
                Text(
                    when (phase.verdict) {
                        Verdict.VOICETWIN -> "AI-generated (VoiceTwin) likely"
                        Verdict.OTHER -> "A watermark was found, but not VoiceTwin's"
                        Verdict.NONE -> "No VoiceTwin watermark found"
                    },
                    style = MaterialTheme.typography.headlineSmall,
                )
                Text("Watermark probability ${phase.percent} %", color = Twin.Mist, modifier = Modifier.testTag("probability"))
                if (phase.verdict == Verdict.NONE) {
                    Text("A missing watermark does not prove a recording is real.", style = MaterialTheme.typography.bodySmall, color = Twin.Mist)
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
            Button(
                onClick = onPick,
                shape = RoundedCornerShape(28.dp),
                modifier = Modifier.fillMaxWidth().height(56.dp).testTag("pick"),
            ) { Text("Choose audio file", style = MaterialTheme.typography.titleMedium) }
        }
    }
}

/** The watermark probability as a ring that fills from empty when the result arrives, with the number inside. */
@Composable
private fun Gauge(value: Float, tint: Color, modifier: Modifier) {
    val shown = remember { Animatable(0f) }
    LaunchedEffect(value) { shown.animateTo(value.coerceIn(0f, 1f), tween(900, easing = CubicBezierEasing(0.2f, 0f, 0f, 1f))) }
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val r = size.minDimension * 0.4f
            val tl = Offset(size.width / 2 - r, size.height / 2 - r)
            drawCircle(Twin.Rim, r, style = Stroke(10.dp.toPx()))
            drawArc(tint, -90f, 360f * shown.value, false, tl, Size(r * 2, r * 2), style = Stroke(10.dp.toPx(), cap = StrokeCap.Round))
        }
        Text("${(shown.value * 100).roundToInt()}%", style = MaterialTheme.typography.displayMedium, color = tint)
    }
}
