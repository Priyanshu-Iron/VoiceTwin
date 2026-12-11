package com.voicetwin.background

import kotlinx.coroutines.flow.MutableSharedFlow

/** Records what the view models ask to keep alive; [stop] plays the notification's Stop button. */
class FakeKeepAlive : KeepAlive {
    data class Notice(val work: Work, val title: String, val text: String?)

    var current: Notice? = null
        private set
    val held = mutableListOf<Notice>()
    override val stopRequests = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    override fun hold(work: Work, title: String, text: String?) {
        Notice(work, title, text).also { current = it; held += it }
    }

    override fun release(work: Work) {
        if (current?.work == work) current = null
    }

    fun stop() {
        stopRequests.tryEmit(Unit)
    }
}
