package com.voicetwin.ui

import android.os.Build
import android.os.PowerManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.preferredFrameRate

/**
 * Which refresh rate the app asks the display for. Android only gives an app 60 Hz (90 Hz while
 * touched) unless it asks; on a 120 Hz panel, scrolling and screen changes look smoother at 120.
 */
object FrameRates {
    /** The orb spins all the time, also while the engine speaks: 60 Hz keeps its drawing cost low. */
    const val AMBIENT = 60f

    /** PowerManager.THERMAL_STATUS_MODERATE: from here on, the app stops asking for more. */
    private const val WARM = 2

    /**
     * The rate to ask for, from the display's [rates] (Hz) at [thermalStatus]
     * (PowerManager.THERMAL_STATUS_*): the highest one when it is above 60 Hz, or 0 (let the
     * system choose) when there is none or the phone is warm.
     */
    fun pick(rates: List<Float>, thermalStatus: Int): Float {
        if (thermalStatus >= WARM) return 0f
        val top = rates.maxOrNull() ?: return 0f
        return if (top > AMBIENT + 1f) top else 0f
    }
}

/** [FrameRates.pick] for this window's display and the phone's current heat, kept up to date. */
@Composable
fun rememberTopFrameRate(): Float {
    val view = LocalView.current
    val context = LocalContext.current
    val rates = remember(view) {
        val display = view.display ?: return@remember emptyList()
        val now = display.mode
        display.supportedModes
            .filter { it.physicalWidth == now.physicalWidth && it.physicalHeight == now.physicalHeight }
            .map { it.refreshRate }
    }
    var thermal by remember { mutableIntStateOf(0) }
    if (Build.VERSION.SDK_INT >= 29) {
        DisposableEffect(context) {
            val pm = context.getSystemService(PowerManager::class.java)
            thermal = pm.currentThermalStatus
            val listener = PowerManager.OnThermalStatusChangedListener { thermal = it }
            pm.addThermalStatusListener(context.mainExecutor, listener)
            onDispose { pm.removeThermalStatusListener(listener) }
        }
    }
    return FrameRates.pick(rates, thermal)
}

/**
 * Asks for [rate] Hz while this content changes (0: no request). A layer votes only when it
 * redraws, so the display can still drop its rate when nothing on screen moves.
 */
fun Modifier.frameRate(rate: Float): Modifier =
    (if (rate > 0f) preferredFrameRate(rate) else this).graphicsLayer()
