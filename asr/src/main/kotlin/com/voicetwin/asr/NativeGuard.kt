package com.voicetwin.asr

import kotlinx.coroutines.sync.Mutex

/**
 * Serialises calls into one native sherpa-onnx object and makes [close] safe while a call runs.
 * Cancelling a coroutine does not stop a native decode, so freeing the object then would be a
 * use-after-free; instead the running call frees it when it returns.
 */
internal class NativeGuard {
    private val mutex = Mutex()
    @Volatile private var closeRequested = false

    suspend fun <T> use(release: () -> Unit, block: suspend () -> T): T {
        mutex.lock()
        try {
            return block()
        } finally {
            mutex.unlock()
            if (closeRequested) close(release)
        }
    }

    /** Frees now if idle; otherwise the call in progress frees on its way out. */
    fun close(release: () -> Unit) {
        closeRequested = true
        if (!mutex.tryLock()) return
        try {
            if (closeRequested) {
                closeRequested = false
                release()
            }
        } finally {
            mutex.unlock()
        }
    }
}
