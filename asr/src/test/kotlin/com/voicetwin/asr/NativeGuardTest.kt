package com.voicetwin.asr

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Test

class NativeGuardTest {
    @Test
    fun close_whenIdle_releasesNow() {
        var released = 0
        NativeGuard().close { released++ }
        assertEquals(1, released)
    }

    @Test
    fun close_duringUse_waitsForTheCallToFinish() = runTest {
        val g = NativeGuard()
        var released = 0
        val gate = CompletableDeferred<Unit>()
        val call = async { g.use({ released++ }) { gate.await(); "done" } }
        yield()
        g.close { released++ }
        assertEquals("native object freed while in use", 0, released)
        gate.complete(Unit)
        assertEquals("done", call.await())
        assertEquals(1, released)
    }

    @Test
    fun use_withoutClose_neverReleases() = runTest {
        var released = 0
        val g = NativeGuard()
        repeat(3) { g.use({ released++ }) { } }
        assertEquals(0, released)
    }
}
