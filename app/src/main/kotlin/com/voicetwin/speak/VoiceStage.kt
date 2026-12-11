package com.voicetwin.speak

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.text.lerp
import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.voicetwin.engine.api.Lang
import com.voicetwin.ui.orb.VoiceOrb
import com.voicetwin.ui.orb.reducedMotion
import com.voicetwin.ui.theme.SpokenNow
import com.voicetwin.ui.theme.Twin
import kotlin.math.sin

/**
 * The Speak screen's stage: the 3D voice orb. Idle: still, in the twin colours. Preparing: turning
 * slowly and breathing while the first sentence is cloned. Speaking: the colour of the sentence's
 * language, swelling with that sentence's own loudness, its ring filling as the sentence plays.
 */
@Composable
fun VoiceStage(phase: SpeakPhase, lines: List<SpokenLine>, live: LiveLevels?, modifier: Modifier = Modifier) {
    val speaking = phase as? SpeakPhase.Speaking
    val current = speaking?.let { lines.getOrNull(it.sentence - 1) }
    val accent by animateColorAsState(current?.let { Twin.of(it.lang) } ?: Twin.Mist, label = "accent")
    val still = reducedMotion()
    var clock by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(speaking != null, still) {
        if (speaking == null || still) return@LaunchedEffect
        val t0 = withInfiniteAnimationFrameNanos { it }
        while (true) {
            val t = withInfiniteAnimationFrameNanos { it }
            clock = (t - t0) / 1e9f
        }
    }
    val playing = live?.takeIf { speaking != null && it.sentence == speaking.sentence - 1 }
    val liveStart = remember(playing) { clock }
    val pos = { playing?.let { (clock - liveStart) * it.perSecond } ?: 0f }

    // Small while you type; grows when you tap Speak.
    val height by animateDpAsState(if (speaking != null) 300.dp else 210.dp, label = "stageHeight")
    Column(modifier.fillMaxWidth()) {
        Box(
            Modifier.fillMaxWidth().height(height).testTag("stage")
                .semantics { contentDescription = if (current != null) "Voice orb, speaking" else "Voice orb" },
        ) {
            VoiceOrb(
                Modifier.fillMaxWidth().height(height),
                color = { if (speaking == null) null else if (current != null) accent else Twin.Mist },
                spin = { if (speaking == null || still) 0.6f else 0.6f + clock * if (current == null) 0.6f else 0.35f },
                level = {
                    when {
                        speaking == null || still -> 0f
                        playing == null -> 0.12f * (1 + sin(clock * 3f))
                        else -> {
                            val i = pos().toInt()
                            maxOf(playing.values.getOrElse(i - 1) { 0f }, playing.values.getOrElse(i) { 0f }, playing.values.getOrElse(i + 1) { 0f })
                        }
                    }
                },
                progress = {
                    when {
                        speaking == null || speaking.sentence == 0 -> null
                        playing == null || playing.values.isEmpty() || still -> null
                        else -> pos() / playing.values.size
                    }
                },
            )
        }
        if (speaking != null) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    when {
                        speaking.sentence == 0 -> "Preparing the first sentence…"
                        current != null -> "Speaking ${if (current.lang == Lang.HI) "Hindi" else "English"} with ${current.engine}"
                        else -> "Speaking"
                    },
                    style = MaterialTheme.typography.labelLarge,
                    color = if (current != null) accent else Twin.Mist,
                    modifier = Modifier.weight(1f),
                )
                if (speaking.sentence > 0) {
                    Text(
                        "Sentence ${speaking.sentence} of ${speaking.count}",
                        style = MaterialTheme.typography.labelMedium,
                        color = Twin.Mist,
                        modifier = Modifier.testTag("progress"),
                    )
                }
            }
        }
    }
}

/** The sentences of the current Speak; the one playing is large, with its language's colour on the left. */
@Composable
fun SpokenLines(lines: List<SpokenLine>, playing: Int, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        lines.forEachIndexed { i, line ->
            val now = i == playing
            val requester = remember { BringIntoViewRequester() }
            if (now) LaunchedEffect(i) { requester.bringIntoView() }
            Row(Modifier.height(IntrinsicSize.Min).bringIntoViewRequester(requester)) {
                val bar by animateFloatAsState(if (now) 1f else if (i < playing) 0.45f else 0.2f, tween(360), label = "bar")
                Box(
                    Modifier.width(3.dp).fillMaxHeight().clip(RoundedCornerShape(2.dp))
                        .background(Twin.of(line.lang).copy(alpha = bar)),
                )
                val grow by animateFloatAsState(if (now) 1f else 0f, tween(360), label = "grow")
                val tint by animateColorAsState(
                    when {
                        now -> Twin.Paper
                        i < playing -> Twin.Mist
                        else -> Twin.Mist.copy(alpha = 0.55f)
                    },
                    tween(360), label = "tint",
                )
                Text(
                    line.text,
                    style = lerp(MaterialTheme.typography.bodyLarge, SpokenNow, grow),
                    color = tint,
                    modifier = Modifier.padding(start = 14.dp),
                )
            }
        }
    }
}
