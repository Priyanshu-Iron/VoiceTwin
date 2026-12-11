package com.voicetwin.ui.orb

import android.provider.Settings
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.voicetwin.ui.FrameRates
import com.voicetwin.ui.frameRate
import com.voicetwin.ui.theme.Twin
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/** [n] points spread evenly over the unit sphere (Fibonacci lattice), as x,y,z triples. */
internal fun spherePoints(n: Int): FloatArray {
    val out = FloatArray(n * 3)
    val golden = PI * (3 - sqrt(5.0))
    for (i in 0 until n) {
        val y = 1 - 2 * (i + 0.5) / n
        val r = sqrt(1 - y * y)
        val a = golden * i
        out[i * 3] = (r * cos(a)).toFloat()
        out[i * 3 + 1] = y.toFloat()
        out[i * 3 + 2] = (r * sin(a)).toFloat()
    }
    return out
}

/** True when the user turned animations off (Developer options or Accessibility "Remove animations"). */
@Composable
fun reducedMotion(): Boolean {
    val cr = LocalContext.current.contentResolver
    return remember(cr) { Settings.Global.getFloat(cr, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
}

private const val POINTS = 380
private const val TILT = 0.42f

/**
 * VoiceTwin's 3D voice: a sphere of points, perspective-projected and shaded by depth, inside a
 * thin instrument ring. [color] null = the twin look (marigold half for Hindi, lagoon half for
 * English). [level] (0..1) swells the surface with the voice; [progress] fills the ring.
 * Values are lambdas read at draw time, so an animation redraws without recomposing.
 */
@Composable
fun VoiceOrb(
    modifier: Modifier = Modifier,
    color: () -> Color? = { null },
    spin: () -> Float = { 0.6f },
    level: () -> Float = { 0f },
    assemble: () -> Float = { 1f },
    progress: () -> Float? = { null },
) {
    val pts = remember { spherePoints(POINTS) }
    val scatter = remember {
        val rnd = Random(7)
        FloatArray(POINTS * 3) { (rnd.nextFloat() * 2 - 1) * 2.4f }
    }
    Canvas(modifier) {
        val c = color()
        val s = spin()
        val lv = level().coerceIn(0f, 1f)
        val k = assemble().coerceIn(0f, 1f)
        val ease = 1 - (1 - k).pow(3)
        val cx = size.width / 2
        val cy = size.height / 2
        val r0 = min(size.width, size.height) * 0.31f
        val cosS = cos(s); val sinS = sin(s)
        val cosT = cos(TILT); val sinT = sin(TILT)

        // Instrument ring: hairline circle, slowly counter-turning ticks, and the progress arc.
        val ring = r0 * 1.32f
        drawCircle(Twin.Rim, ring, Offset(cx, cy), style = Stroke(1.dp.toPx()))
        val tickTurn = -s * 0.25f
        for (t in 0 until 60) {
            val a = tickTurn + t * (2 * PI / 60).toFloat()
            val long = t % 5 == 0
            val r1 = ring + 6.dp.toPx()
            val r2 = r1 + (if (long) 7.dp else 3.dp).toPx()
            drawLine(
                Twin.Mist.copy(alpha = if (long) 0.45f else 0.22f),
                Offset(cx + r1 * cos(a), cy + r1 * sin(a)), Offset(cx + r2 * cos(a), cy + r2 * sin(a)),
                strokeWidth = 1.dp.toPx(),
            )
        }
        progress()?.let { p ->
            drawArc(
                c ?: Twin.Paper, -90f, 360f * p.coerceIn(0f, 1f), useCenter = false,
                topLeft = Offset(cx - ring, cy - ring), size = Size(ring * 2, ring * 2),
                style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round),
            )
        }

        // The sphere: back points first so nearer ones overlap them.
        for (pass in 0..1) {
            for (i in 0 until POINTS) {
                var x = pts[i * 3]; var y = pts[i * 3 + 1]; var z = pts[i * 3 + 2]
                if (k < 1f) {
                    x += (scatter[i * 3] - x) * (1 - ease)
                    y += (scatter[i * 3 + 1] - y) * (1 - ease)
                    z += (scatter[i * 3 + 2] - z) * (1 - ease)
                }
                val x1 = x * cosS + z * sinS
                val z1 = -x * sinS + z * cosS
                val y2 = y * cosT - z1 * sinT
                val z2 = y * sinT + z1 * cosT
                if ((z2 >= 0f) != (pass == 1)) continue
                val ripple = 1 + lv * 0.2f * (0.55f + 0.45f * sin(9 * pts[i * 3 + 1] + 6 * pts[i * 3] + s * 5))
                val persp = 1 / (1 - z2 * 0.3f)
                val scale = r0 * ripple * persp
                val depth = ((z2 + 1) / 2).coerceIn(0f, 1f)
                val base = c ?: lerp(Twin.Marigold, Twin.Lagoon, ((x1 + 0.18f) / 0.36f).coerceIn(0f, 1f))
                drawCircle(
                    base.copy(alpha = (0.1f + 0.9f * depth * depth) * (0.35f + 0.65f * ease)),
                    radius = (0.8f + 1.6f * depth + lv * 0.8f).dp.toPx(),
                    center = Offset(cx + x1 * scale, cy + y2 * scale),
                )
            }
        }
    }
}

/**
 * [VoiceOrb] turning on its own frame clock while [spinning] (still when animations are off),
 * swelling with [level] (0..1, e.g. the microphone level while recording).
 */
@Composable
fun LiveOrb(
    modifier: Modifier = Modifier,
    color: Color? = null,
    level: Float = 0f,
    spinning: Boolean = true,
    progress: Float? = null,
) {
    val still = reducedMotion()
    val clock = remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    androidx.compose.runtime.LaunchedEffect(spinning, still) {
        if (!spinning || still) return@LaunchedEffect
        val t0 = androidx.compose.animation.core.withInfiniteAnimationFrameNanos { it } - (clock.floatValue * 1e9f).toLong()
        while (true) {
            val t = androidx.compose.animation.core.withInfiniteAnimationFrameNanos { it }
            clock.floatValue = (t - t0) / 1e9f
        }
    }
    val shown = androidx.compose.animation.core.animateFloatAsState(if (still) 0f else level, label = "level")
    VoiceOrb(
        // Spins on every frame, also while the engine speaks: 60 Hz, even when the app asks for 120.
        modifier.frameRate(FrameRates.AMBIENT),
        color = { color },
        spin = { 0.6f + clock.floatValue * 0.4f },
        level = { shown.value },
        progress = { progress },
    )
}
