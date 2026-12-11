package com.voicetwin.createvoice

import kotlin.math.roundToInt
import com.voicetwin.ui.theme.BackButton
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.ui.draw.clip
import com.voicetwin.ui.orb.LiveOrb
import com.voicetwin.ui.theme.SpokenNow
import com.voicetwin.ui.theme.Twin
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
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.size
import androidx.compose.ui.semantics.Role
import androidx.compose.material3.RadioButton
import androidx.compose.foundation.selection.selectable

interface CreateVoiceActions {
    fun start()
    fun stop()
    fun retry()
    fun editRefText(text: String)
    fun play()
    fun playCut(index: Int) {}
    fun chooseCut(index: Int) {}
    fun skipTest() {}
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
    val playing by vm.playing.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var micDenied by rememberSaveable { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        micDenied = !granted
        if (granted) vm.start()
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { vm.onBackground() }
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
            override fun playCut(index: Int) = vm.playCut(index)
            override fun chooseCut(index: Int) = vm.chooseCut(index)
            override fun skipTest() = vm.skipTest()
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
        topBar = { TopAppBar(title = { Text(vm.retake?.let { "Record ${it.lang.label()} again" } ?: "Create voice", style = MaterialTheme.typography.titleLarge) }, navigationIcon = { BackButton(onBack) }) },
    ) { pad ->
        CreateVoiceContent(state, micDenied, actions, Modifier.fillMaxSize().padding(pad), playing = playing, steps = vm.retake == null)
    }
}

@Composable
fun CreateVoiceContent(
    state: CreateVoiceState,
    micDenied: Boolean,
    actions: CreateVoiceActions,
    modifier: Modifier = Modifier,
    /** What plays: CreateVoiceViewModel.WHOLE_TAKE, a prompt cut's index, or null. */
    playing: Int? = null,
    /** The Hindi then English step pills (hidden when re-recording one language). */
    steps: Boolean = true,
) {
    Column(
        modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (steps) when (state) {
            is CreateVoiceState.Ready -> Steps(state.lang)
            is CreateVoiceState.Recording -> Steps(state.lang)
            is CreateVoiceState.Processing -> Steps(state.lang)
            is CreateVoiceState.Rejected -> Steps(state.lang)
            is CreateVoiceState.Review -> Steps(state.lang)
            is CreateVoiceState.Naming -> Steps(null)
            else -> Unit
        }
        AnimatedContent(
            targetState = state,
            contentKey = { it::class to ((it as? CreateVoiceState.Ready)?.lang ?: (it as? CreateVoiceState.Recording)?.lang) },
            transitionSpec = { (fadeIn(tween(280, delayMillis = 60)) + scaleIn(tween(280, delayMillis = 60), initialScale = 0.97f)) togetherWith fadeOut(tween(140)) },
            label = "step",
        ) { state ->
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        when (state) {
            CreateVoiceState.Checking, CreateVoiceState.Saving -> CircularProgressIndicator()
            is CreateVoiceState.MissingModels -> {
                Text("Some models are not installed yet", style = MaterialTheme.typography.headlineSmall)
                Text("Create Voice needs: ${state.packIds.joinToString()}.", Modifier.testTag("missingPacks"))
                Button(actions::openModels, Modifier.testTag("setupModels")) { Text("Set up models") }
            }
            is CreateVoiceState.Ready -> {
                LiveOrb(Modifier.fillMaxWidth().height(190.dp), color = Twin.of(state.lang), spinning = false)
                Text("Read these out loud, in order, somewhere quiet", style = MaterialTheme.typography.labelLarge, color = Twin.Mist)
                Script(state.sentence, state.prompts, state.lang)
                if (micDenied) {
                    Text(
                        "VoiceTwin needs the microphone to record your voice. The recording stays on this phone.",
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.testTag("micDenied"),
                    )
                    OutlinedButton(actions::openSettings, Modifier.testTag("openSettings")) { Text("Open settings") }
                }
                BigButton("Start recording", actions::start, Modifier.testTag("startRecording"))
            }
            is CreateVoiceState.Recording -> {
                val level = ((state.dbfs + 60f) / 60f).coerceIn(0f, 1f)
                LiveOrb(
                    Modifier.fillMaxWidth().height(240.dp).testTag("level"),
                    color = Twin.of(state.lang),
                    level = level,
                    progress = (state.elapsedMs / CreateVoiceViewModel.MAX_MS.toFloat()).coerceIn(0f, 1f),
                )
                Text(
                    "Recording ${state.elapsedMs / 1000} s",
                    style = MaterialTheme.typography.headlineSmall,
                )
                Text(
                    if (state.elapsedMs < CreateVoiceViewModel.MIN_MS) "Keep going. You can stop after ${CreateVoiceViewModel.MIN_MS / 1000} s."
                    else "Stop whenever you like. It stops by itself at ${CreateVoiceViewModel.MAX_MS / 1000} s.",
                    color = Twin.Mist,
                )
                Script(state.sentence, state.prompts, state.lang)
                BigButton("Stop", actions::stop, Modifier.testTag("stopRecording"), enabled = state.elapsedMs >= CreateVoiceViewModel.MIN_MS)
            }
            is CreateVoiceState.Processing -> {
                LiveOrb(Modifier.fillMaxWidth().height(220.dp), color = Twin.Mist, level = 0.15f)
                Text("Checking your ${state.lang.label()} take…", style = MaterialTheme.typography.headlineSmall)
                Text("Trimming silence, transcribing and checking the consent sentence. This stays on your phone.", color = Twin.Mist)
            }
            is CreateVoiceState.Rejected -> {
                Text("Let's try that again", style = MaterialTheme.typography.headlineSmall)
                state.reasons.forEach { Text("• ${it.message()}") }
                state.transcript?.let { Text("We heard: “$it”", style = MaterialTheme.typography.bodySmall, color = Twin.Mist) }
                BigButton("Try again", actions::retry, Modifier.testTag("retry"))
            }
            is CreateVoiceState.Review -> {
                Text("Your ${state.lang.label()} take sounds good", style = MaterialTheme.typography.headlineSmall)
                Text("Check the text matches exactly what you said. The voice engine uses it as the reference transcript.", color = Twin.Mist)
                OutlinedTextField(
                    value = state.refText,
                    onValueChange = actions::editRefText,
                    label = { Text("What you said") },
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier.fillMaxWidth().testTag("refText"),
                )
                if (state.cuts.size > 1) PromptCuts(state, playing, actions)
                BigButton("Use this take", actions::accept, Modifier.testTag("accept"), enabled = state.refText.isNotBlank() && !state.cutBusy && state.testing == null)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(actions::play, Modifier.weight(1f).testTag("play")) {
                        Text(if (playing == CreateVoiceViewModel.WHOLE_TAKE) "Stop" else "Play")
                    }
                    OutlinedButton(actions::retry, Modifier.weight(1f).testTag("redo")) { Text("Record again") }
                }
            }
            is CreateVoiceState.Naming -> {
                LiveOrb(Modifier.fillMaxWidth().height(190.dp), spinning = false)
                Text("Name this voice", style = MaterialTheme.typography.headlineSmall)
                OutlinedTextField(
                    value = state.name,
                    onValueChange = actions::setName,
                    label = { Text("Name") },
                    singleLine = true,
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier.fillMaxWidth().testTag("name"),
                )
                BigButton("Save voice", actions::save, Modifier.testTag("save"), enabled = state.name.isNotBlank())
            }
            is CreateVoiceState.Saved -> Text("Saved.")
            is CreateVoiceState.Failed -> {
                Text(state.message, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("failed"))
                BigButton("Try again", actions::retry, Modifier.testTag("retry"))
            }
        }
        }
        }
    }
}

/** The two takes, in order: Hindi then English. [current] null = both done. */
@Composable
private fun Steps(current: Lang?) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(Lang.HI, Lang.EN).forEachIndexed { i, lang ->
            val done = current == null || (current == Lang.EN && lang == Lang.HI)
            val now = lang == current
            val tint = Twin.of(lang)
            Surface(
                shape = RoundedCornerShape(50),
                color = if (now) tint.copy(alpha = 0.18f) else Twin.Deck,
                border = BorderStroke(1.dp, if (now || done) tint else Twin.Rim),
            ) {
                Text(
                    "${i + 1}  ${lang.label()}${if (done) "  ✓" else ""}",
                    style = MaterialTheme.typography.labelLarge,
                    color = if (now || done) tint else Twin.Mist,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                )
            }
        }
    }
}

/** What to read: the consent sentence (it must come first), then the everyday prompts. */
@Composable
private fun Script(consent: String, prompts: List<String>, lang: Lang) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        SentenceBlock(consent, lang)
        prompts.forEach { p ->
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                Box(Modifier.width(3.dp).fillMaxHeight().clip(RoundedCornerShape(2.dp)).background(Twin.of(lang).copy(alpha = 0.4f)))
                Text(p, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(start = 14.dp))
            }
        }
        if (prompts.isEmpty()) {
            Text("Then keep talking naturally in ${lang.label()}: 6 to 12 seconds in total.", color = Twin.Mist)
        }
    }
}

@Composable
private fun SentenceBlock(sentence: String, lang: Lang) {
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        Box(Modifier.width(3.dp).fillMaxHeight().clip(RoundedCornerShape(2.dp)).background(Twin.of(lang)))
        Text(sentence, style = SpokenNow, modifier = Modifier.padding(start = 14.dp).testTag("sentence"))
    }
}

@Composable
private fun BigButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    Button(onClick, modifier.fillMaxWidth().height(56.dp), enabled = enabled, shape = RoundedCornerShape(28.dp)) {
        Text(text, style = MaterialTheme.typography.titleMedium)
    }
}

/**
 * The 3–6 s parts of the take the voice can copy. The app speaks a test sentence from each and
 * picks the one that sounds most like the whole take; the user can still listen and pick another.
 */
@Composable
private fun PromptCuts(state: CreateVoiceState.Review, playing: Int?, actions: CreateVoiceActions) {
    val best = state.scores.indices.filter { state.scores[it] != null }.maxByOrNull { state.scores[it]!! }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Twin.Deck).padding(vertical = 8.dp).testTag("cuts"),
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
            Text("The part your voice copies", style = MaterialTheme.typography.titleSmall)
            Text(
                when {
                    state.testing != null -> "Testing part ${state.testing + 1} of ${state.cuts.size}: speaking a test sentence from each part to find the one that sounds most like you."
                    state.testNote != null -> state.testNote
                    best != null -> "Picked the part that sounds most like you. Listen, and choose another if it has a cough or a rushed word."
                    else -> "Pick the clearest part, without a cough or a rushed word."
                },
                style = MaterialTheme.typography.bodySmall,
                color = Twin.Mist,
                modifier = Modifier.testTag("cutsNote"),
            )
            if (state.testing != null) {
                TextButton(actions::skipTest, Modifier.testTag("skipTest")) { Text("Skip the test") }
            }
        }
        state.cuts.forEachIndexed { i, r ->
            Row(
                Modifier.fillMaxWidth().selectable(selected = state.cut == i, onClick = { actions.chooseCut(i) }, role = Role.RadioButton)
                    .padding(horizontal = 8.dp).testTag("cut:$i"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = state.cut == i, onClick = null)
                Column(Modifier.weight(1f).padding(start = 8.dp)) {
                    Text("Part ${i + 1}, ${secs(r.first)} to ${secs(r.last + 1)} s", style = MaterialTheme.typography.bodyLarge)
                    state.scores.getOrNull(i)?.let { m ->
                        Text(
                            "Voice match ${(m * 100).roundToInt().coerceIn(0, 100)}%" + if (i == best && state.scores.count { it != null } > 1) ", best" else "",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (i == best) Twin.Lagoon else Twin.Mist,
                            modifier = Modifier.testTag("cutScore:$i"),
                        )
                    }
                }
                if ((state.cut == i && state.cutBusy) || state.testing == i) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                }
                TextButton({ actions.playCut(i) }, Modifier.testTag("playCut:$i")) { Text(if (playing == i) "Stop" else "Play") }
            }
        }
    }
}

private fun secs(at24k: Int) = String.format(java.util.Locale.US, "%.1f", at24k / 24000.0)

