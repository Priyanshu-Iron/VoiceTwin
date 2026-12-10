package com.voicetwin.engine.api

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test

class EngineHostTest {
    private val log = mutableListOf<String>()

    private inner class Fake(override val id: String) : VoiceCloneEngine {
        override val languages = setOf(Lang.EN)
        override val sampleRate = 24000
        override suspend fun load() { log += "load $id" }
        override fun unload() { log += "unload $id" }
        override fun synthesize(text: String, ref: ReferenceClip, params: SynthParams): Flow<FloatArray> = emptyFlow()
    }

    private val created = mutableMapOf<String, Int>()
    private val host = EngineHost(
        mapOf(
            "a" to { created.merge("a", 1, Int::plus); Fake("a") },
            "b" to { created.merge("b", 1, Int::plus); Fake("b") },
        )
    )

    @Test
    fun acquire_loadsOnce() = runBlocking {
        val e1 = host.acquire("a")
        val e2 = host.acquire("a")
        assertSame(e1, e2)
        assertEquals(listOf("load a"), log)
        assertEquals("a", host.loadedId)
    }

    @Test
    fun switch_unloadsPrevious() = runBlocking {
        host.acquire("a")
        host.acquire("b")
        assertEquals(listOf("load a", "unload a", "load b"), log)
        assertEquals("b", host.loadedId)
        host.acquire("a")
        assertEquals(1, created["a"]) // engines are created once and reused
    }

    @Test
    fun trim_unloads() = runBlocking {
        host.acquire("a")
        host.trim()
        assertEquals(listOf("load a", "unload a"), log)
        assertNull(host.loadedId)
        host.trim()
        assertEquals(2, log.size)
    }

    @Test
    fun unknownId_throws() {
        assertThrows(IllegalArgumentException::class.java) { runBlocking { host.acquire("zzz") } }
    }

    @Test
    fun failedLoad_leavesNothingLoaded() = runBlocking {
        val h = EngineHost(mapOf("x" to { object : VoiceCloneEngine by Fake("x") { override suspend fun load() = throw MissingModelException(listOf("p")) } }))
        assertThrows(MissingModelException::class.java) { runBlocking { h.acquire("x") } }
        assertNull(h.loadedId)
    }

    @Test
    fun exclusive_runsOneSynthesisAtATime() = runBlocking {
        val events = mutableListOf<String>()
        val gate = CompletableDeferred<Unit>()
        val first = launch { host.exclusive { events += "speak start"; gate.await(); events += "speak end" } }
        yield()
        val second = launch { host.exclusive { events += "tts start" } }
        yield()
        assertEquals(listOf("speak start"), events)
        gate.complete(Unit)
        joinAll(first, second)
        assertEquals(listOf("speak start", "speak end", "tts start"), events)
    }
}
