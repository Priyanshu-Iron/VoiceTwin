package com.voicetwin.speak

import com.voicetwin.ui.theme.BackButton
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
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import java.util.Locale
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.material3.FilledTonalButton
import androidx.compose.runtime.key
import androidx.compose.ui.text.style.TextOverflow
import com.voicetwin.ui.theme.Twin
import java.time.Instant
import kotlin.math.roundToInt
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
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
    fun playClip(id: String)
    fun saveClip(id: String)
    fun shareClip(id: String)
    fun deleteClip(id: String)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SpeakRoute(onBack: () -> Unit, onOpenModels: () -> Unit, vm: SpeakViewModel = hiltViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    // No stop on ON_STOP: speaking carries on in the background (WorkService) until done or Stop.
    val context = LocalContext.current
    // Ask once for notifications (Android 13+) so the Speaking notice and its Stop button show; speak either way.
    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { vm.speak() }
    val speakAsking = {
        val prefs = context.getSharedPreferences("ui", Context.MODE_PRIVATE)
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
            !prefs.getBoolean("askedNotifications", false)
        ) {
            prefs.edit().putBoolean("askedNotifications", true).apply()
            askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            vm.speak()
        }
    }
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
            override fun speak() = speakAsking()
            override fun cancel() = vm.cancel()
            override fun openModels() = onOpenModels()
            override fun dismiss() = vm.dismiss()
            override fun save() = vm.save()
            override fun share() = vm.share()
            override fun setHighQuality(on: Boolean) = vm.setHighQuality(on)
            override fun playClip(id: String) = vm.playClip(id)
            override fun saveClip(id: String) { vm.saveClip(id) }
            override fun shareClip(id: String) { vm.shareClip(id) }
            override fun deleteClip(id: String) = vm.deleteClip(id)
        }
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = {},
                navigationIcon = { BackButton({ vm.cancel(); onBack() }) },
            )
        },
    ) { pad -> SpeakContent(ui, actions, Modifier.fillMaxSize().padding(pad)) }
}

@Composable
fun SpeakContent(ui: SpeakUi, a: SpeakActions, modifier: Modifier = Modifier) {
    Column(
        modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp).animateContentSize(tween(260)),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        when (val p = ui.phase) {
            SpeakPhase.Loading -> LinearProgressIndicator(Modifier.fillMaxWidth())
            SpeakPhase.NoVoice -> Text("This voice no longer exists.")
            else -> {
                val speaking = p as? SpeakPhase.Speaking
                if (speaking == null) {
                    Column {
                        Text(ui.voice?.name.orEmpty(), style = MaterialTheme.typography.displaySmall)
                        Text(
                            ui.firstAudioMs?.let { "First audio in ${String.format(Locale.US, "%.1f", it / 1000.0)} s" }
                                ?: "Type Hindi, English or both. It speaks in this voice.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                VoiceStage(p, ui.lines, ui.live)
                AnimatedContent(
                    targetState = speaking != null,
                    transitionSpec = { (fadeIn(tween(260, delayMillis = 80)) + slideInVertically(tween(320)) { it / 10 }) togetherWith fadeOut(tween(120)) },
                    label = "speakMode",
                ) { speakingMode ->
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                if (speakingMode) {
                    val sp = ui.phase as? SpeakPhase.Speaking
                    SpokenLines(ui.lines, playing = sp?.let { it.sentence - 1 } ?: ui.lines.size)
                    OutlinedButton(onClick = a::cancel, modifier = Modifier.fillMaxWidth().height(52.dp).testTag("cancel")) { Text("Stop") }
                } else {
                    OutlinedTextField(
                        value = ui.text,
                        onValueChange = a::setText,
                        placeholder = { Text("आज मौसम बहुत अच्छा है. Let's go for a walk.") },
                        shape = RoundedCornerShape(20.dp),
                        textStyle = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp).testTag("text"),
                    )
                    ui.message?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("message")) }
                    ui.info?.let { Text(it, color = MaterialTheme.colorScheme.secondary, modifier = Modifier.testTag("info")) }
                    when (p) {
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
                        else -> {
                            Button(
                                onClick = a::speak,
                                enabled = ui.text.isNotBlank(),
                                shape = RoundedCornerShape(28.dp),
                                modifier = Modifier.fillMaxWidth().height(56.dp).testTag("speak"),
                            ) { Text("Speak", style = MaterialTheme.typography.titleMedium) }
                            if (ui.canSave) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(onClick = a::save, modifier = Modifier.weight(1f).testTag("save")) { Text("Save") }
                                    OutlinedButton(onClick = a::share, modifier = Modifier.weight(1f).testTag("share")) { Text("Share") }
                                }
                            }
                        }
                    }
                    if (ui.clips.isNotEmpty()) Clips(ui.clips, ui.playingClip, a)
                    Controls(ui, a)
                }
                }
                }
                Text(
                    "Generated speech is AI-made and carries an inaudible VoiceTwin watermark. Only use voices you have consent for.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** Below this the clip is unlikely to pass as the same speaker (other people scored 0.2 to 0.4 in our check). */
private const val LOW_MATCH = 0.5f

/** Finished Speaks, newest first: play again without generating, or save, share, delete. */
@Composable
private fun Clips(clips: List<Clip>, playing: String?, a: SpeakActions) {
    val time = remember { DateTimeFormatter.ofPattern("d MMM, HH:mm", Locale.getDefault()) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.testTag("clips")) {
        Column {
            Text("Your clips", style = MaterialTheme.typography.titleMedium)
            Text(
                "Voice match compares each clip with your recording. Your own recordings score about 80 to 90%. Clips under 2 seconds are too short to measure.",
                style = MaterialTheme.typography.bodySmall,
                color = Twin.Mist,
            )
        }
        clips.forEach { c ->
            key(c.id) {
                val now = playing == c.id
                val accent = if (c.engine.startsWith("ZipVoice")) Twin.Lagoon else Twin.Marigold
                Row(
                    Modifier.fillMaxWidth().height(IntrinsicSize.Min).clip(RoundedCornerShape(20.dp)).background(Twin.Deck).testTag("clip:${c.id}"),
                ) {
                    Box(Modifier.width(4.dp).fillMaxHeight().background(if (now) accent else accent.copy(alpha = 0.45f)))
                    Column(Modifier.padding(start = 14.dp, end = 8.dp, top = 12.dp, bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(c.text, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(
                            "${c.engine}, ${String.format(Locale.US, "%.1f", c.durationMs / 1000.0)} s, ${time.format(Instant.ofEpochMilli(c.createdAt).atZone(ZoneId.systemDefault()))}",
                            style = MaterialTheme.typography.bodySmall,
                            color = Twin.Mist,
                        )
                        if (c.durationMs < VOICE_MATCH_MIN_MS) {
                            Text(
                                "Too short for voice match",
                                style = MaterialTheme.typography.labelLarge,
                                color = Twin.Mist,
                                modifier = Modifier.testTag("match:${c.id}"),
                            )
                        } else c.match?.let { m ->
                            Text(
                                "Voice match ${(m * 100).roundToInt().coerceIn(0, 100)}%",
                                style = MaterialTheme.typography.labelLarge,
                                color = if (m < LOW_MATCH) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.testTag("match:${c.id}"),
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            FilledTonalButton({ a.playClip(c.id) }, Modifier.testTag("playClip:${c.id}")) { Text(if (now) "Stop" else "Play") }
                            TextButton({ a.saveClip(c.id) }, Modifier.testTag("saveClip:${c.id}")) { Text("Save") }
                            TextButton({ a.shareClip(c.id) }, Modifier.testTag("shareClip:${c.id}")) { Text("Share") }
                            TextButton({ a.deleteClip(c.id) }, Modifier.testTag("deleteClip:${c.id}")) { Text("Delete", color = Twin.Mist) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Controls(ui: SpeakUi, a: SpeakActions) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(MaterialTheme.colorScheme.surfaceContainer).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("Quality", style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StepsPreset.entries.forEach { preset ->
                FilterChip(
                    selected = ui.preset == preset,
                    onClick = { a.setPreset(preset) },
                    label = { Text("${preset.label} (${preset.steps})") },
                    modifier = Modifier.testTag("preset:${preset.name}"),
                )
            }
        }
        if (ui.preset == null) {
            Text(
                if (ui.highQuality) "Default: Fast for English, Quality for Hindi." else "Default: Fast for English, Balanced for Hindi.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f)) {
                Text("High quality Hindi (slow)")
                Text("IndicF5: richer Hindi, many times slower. Needs its imported pack.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(checked = ui.highQuality, onCheckedChange = a::setHighQuality, modifier = Modifier.testTag("hq"))
        }
        Text("Speed ${String.format(Locale.US, "%.1f", ui.speed)}×", style = MaterialTheme.typography.labelLarge)
        Slider(
            value = ui.speed,
            onValueChange = a::setSpeed,
            valueRange = SpeakViewModel.MIN_SPEED..SpeakViewModel.MAX_SPEED,
            steps = 5,
            modifier = Modifier.testTag("speed"),
        )
    }
}
