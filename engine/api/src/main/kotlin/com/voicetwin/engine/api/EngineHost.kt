package com.voicetwin.engine.api

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Keeps at most one large engine loaded (design §6): acquiring a different engine unloads the
 * current one first. Engines are created once per id and reused.
 */
class EngineHost(private val factories: Map<String, () -> VoiceCloneEngine>) {
    private val mutex = Mutex()
    private val user = Mutex()
    private val engines = mutableMapOf<String, VoiceCloneEngine>()

    @Volatile var loadedId: String? = null
        private set

    /**
     * Runs [block] as the only synthesis in the process (Speak, system TTS): a second caller waits.
     * Without this, two callers on different engines would keep reloading each other's engine
     * and could both be resident.
     */
    suspend fun <T> exclusive(block: suspend () -> T): T = user.withLock { block() }

    suspend fun acquire(engineId: String): VoiceCloneEngine = mutex.withLock {
        val factory = requireNotNull(factories[engineId]) { "unknown engine $engineId" }
        val engine = engines.getOrPut(engineId, factory)
        if (loadedId != engineId) {
            loadedId?.let { engines[it]?.unload() }
            loadedId = null
            engine.load()
            loadedId = engineId
        }
        engine
    }

    /**
     * Unloads the current engine (low memory, app backgrounded). Skipped while an [acquire] is in
     * progress; an engine that is mid-generation defers its own release (see ZipVoiceEngine).
     */
    fun trim() {
        if (!mutex.tryLock()) return
        try {
            loadedId?.let { engines[it]?.unload() }
            loadedId = null
        } finally {
            mutex.unlock()
        }
    }
}
