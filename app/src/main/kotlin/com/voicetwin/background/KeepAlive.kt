package com.voicetwin.background

import kotlinx.coroutines.flow.Flow

/** Long work that should keep going while the user is in another app. */
enum class Work { SPEAKING, PLAYING, CHECKING_TAKE }

/**
 * Keeps VoiceTwin running while [Work] is under way with the app in the background: a foreground
 * service with a notification (see [ForegroundKeepAlive]). The notification names the work and the
 * voice, never the text being spoken.
 */
interface KeepAlive {
    /** Starts, or updates, the notice for [work]. */
    fun hold(work: Work, title: String, text: String? = null)

    /** Ends the notice for [work], if it is the current one. */
    fun release(work: Work)

    /** Emits when the user taps Stop on the speaking or playing notification. */
    val stopRequests: Flow<Unit>
}
