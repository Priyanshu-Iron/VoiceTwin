package com.voicetwin.ui.home

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.voicetwin.ui.orb.VoiceOrb
import com.voicetwin.ui.orb.reducedMotion
import com.voicetwin.ui.theme.Twin
import androidx.compose.foundation.layout.width
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background

class HomeActions(
    val voices: () -> Unit,
    val detector: () -> Unit,
    val models: () -> Unit,
    val bench: () -> Unit,
    val licenses: () -> Unit,
)

/** Home: the twin orb assembles once, then the one thing to do (your voices) and quieter tools below. */
@Composable
fun HomeScreen(a: HomeActions, setup: List<SetupItem> = emptyList()) {
    val still = reducedMotion()
    // Assemble once per launch: coming back to Home (or rotating) must not replay it mid-transition.
    var played by rememberSaveable { mutableStateOf(still) }
    val assemble = remember { Animatable(if (played) 1f else 0f) }
    LaunchedEffect(Unit) {
        if (!played) {
            assemble.animateTo(1f, tween(1400))
            played = true
        }
    }
    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp),
        ) {
            VoiceOrb(
                Modifier.fillMaxWidth().height(280.dp).testTag("homeOrb"),
                spin = { 0.6f - 1.6f * (1 - assemble.value) },
                assemble = { assemble.value },
            )
            Text("VoiceTwin", style = MaterialTheme.typography.displayLarge)
            Text(
                "Your voice in Hindi and English, made on this phone and never uploaded.",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp),
            )
            Spacer(Modifier.height(28.dp))
            Button(
                onClick = a.voices,
                shape = RoundedCornerShape(28.dp),
                modifier = Modifier.fillMaxWidth().height(56.dp).testTag("homeVoices"),
            ) { Text("My voices", style = MaterialTheme.typography.titleMedium) }
            if (Setup.needsAttention(setup)) {
                Spacer(Modifier.height(16.dp))
                SetupCard(setup, a.models)
            }
            Spacer(Modifier.height(20.dp))
            Tool("Check a recording", "Find out whether a clip was made with VoiceTwin.", a.detector)
            Tool("Set up models", "Download or import the voice engines.", a.models)
            Tool("Benchmarks", "Measure speed and memory on this phone.", a.bench)
            Tool("Licenses", "Models, libraries and the typeface.", a.licenses, last = true)
            Spacer(Modifier.height(24.dp))
        }
    }
}

/** What works yet and which model pack each missing part needs; tapping opens Models. */
@Composable
private fun SetupCard(items: List<SetupItem>, openModels: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Twin.Deck)
            .clickable(role = Role.Button, onClick = openModels).padding(16.dp).testTag("setup"),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("Finish setting up", style = MaterialTheme.typography.titleMedium)
        items.forEach { item ->
            Row(verticalAlignment = Alignment.Top, modifier = Modifier.testTag("setup:${item.title}")) {
                Text(
                    if (item.ready) "Ready" else "Missing",
                    style = MaterialTheme.typography.labelLarge,
                    color = if (item.ready) Twin.Mist else if (item.optional) Twin.Mist else Twin.Rose,
                    modifier = Modifier.width(72.dp),
                )
                Column(Modifier.weight(1f)) {
                    Text(item.title, style = MaterialTheme.typography.bodyLarge)
                    if (!item.ready) Text("Needs ${item.missing.joinToString()}", style = MaterialTheme.typography.bodySmall, color = Twin.Mist)
                }
            }
        }
        Text("Open Models to download or import them.", style = MaterialTheme.typography.bodySmall, color = Twin.Paper)
    }
}

@Composable
private fun Tool(title: String, body: String, onClick: () -> Unit, last: Boolean = false) {
    Column {
        Row(
            Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(body, style = MaterialTheme.typography.bodySmall, color = Twin.Mist)
            }
        }
        if (!last) HorizontalDivider(color = Twin.Rim)
    }
}
