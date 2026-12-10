package com.voicetwin.audio

import androidx.test.ext.junit.runners.AndroidJUnit4
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.PI
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class StreamPlayerTest {
    private fun sine(sec: Double, sr: Int = 24000) = FloatArray((sec * sr).toInt()) { 0.1f * sin(2 * PI * 440 * it / sr).toFloat() }

    @Test
    fun playsAllChunks() = runBlocking {
        val seen = CopyOnWriteArrayList<Int>()
        val t0 = System.nanoTime()
        StreamPlayer().play(flowOf(sine(0.3), sine(0.3), sine(0.3)), 24000) { seen += it }
        val ms = (System.nanoTime() - t0) / 1_000_000
        assertEquals(listOf(0, 1, 2), seen)
        assertTrue("took $ms ms", ms in 800..3000)
    }

    @Test
    fun slowProducer_stillPlaysEverything() = runBlocking {
        val t0 = System.nanoTime()
        StreamPlayer().play(flow { emit(sine(0.2)); delay(400); emit(sine(0.2)) }, 24000)
        val ms = (System.nanoTime() - t0) / 1_000_000
        assertTrue("took $ms ms", ms in 580..3000) // first chunk plays during the 400 ms gap
    }

    @Test
    fun cancel_stopsQuickly() = runBlocking {
        val job = launch(Dispatchers.Default) { StreamPlayer().play(flowOf(sine(5.0)), 24000) }
        delay(300)
        val t0 = System.nanoTime()
        job.cancelAndJoin()
        val ms = (System.nanoTime() - t0) / 1_000_000
        assertTrue("cancel took $ms ms", ms < 500)
    }

    @Test
    fun emptyFlow_returns() = runBlocking {
        StreamPlayer().play(flowOf(), 24000)
    }
}
