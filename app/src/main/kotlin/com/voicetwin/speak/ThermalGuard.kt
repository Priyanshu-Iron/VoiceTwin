package com.voicetwin.speak

import kotlinx.coroutines.delay

/** Speaking stopped because the phone reported a severe thermal status. */
class TooHotException : Exception("phone too hot")

/**
 * Keeps synthesis controlled on a warm phone. [status] is Android's thermal status
 * (PowerManager.THERMAL_STATUS_*). Between sentences: cool or light, go on; moderate, rest
 * [restMs] so the chip can shed heat; severe or worse, stop.
 */
class ThermalGuard(private val status: () -> Int, private val restMs: Long = 3_000) {
    suspend fun beforeNextSentence() {
        val s = status()
        if (s >= SEVERE) throw TooHotException()
        if (s >= MODERATE) delay(restMs)
    }

    companion object {
        const val NONE = 0
        const val MODERATE = 2
        const val SEVERE = 3
    }
}
