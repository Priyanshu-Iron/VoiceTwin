package com.voicetwin.audio

import android.Manifest
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RecorderPlayerTest {
    @get:Rule val mic: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.RECORD_AUDIO)

    private val recorder = AudioRecorder(InstrumentationRegistry.getInstrumentation().targetContext)

    @Test
    fun record_oneSecond_returnsAbout48kSamples() = runBlocking {
        val stop = MutableStateFlow(false)
        launch(Dispatchers.Default) { delay(1000); stop.value = true }
        val events = withTimeout(5000) { recorder.record(15_000, stop).toList() }
        val finished = events.last() as RecorderEvent.Finished
        assertTrue("size ${finished.samples48k.size}", finished.samples48k.size in 38_400..76_800)
        assertTrue("levels ${events.size}", events.count { it is RecorderEvent.Level } >= 10)
    }

    @Test
    fun record_maxMs_finishesItself() = runBlocking {
        val events = withTimeout(5000) { recorder.record(500, MutableStateFlow(false)).toList() }
        val finished = events.last() as RecorderEvent.Finished
        assertTrue("size ${finished.samples48k.size}", finished.samples48k.size in 19_200..28_800)
    }

    @Test
    fun cancel_releasesRecorder() = runBlocking {
        val job = launch(Dispatchers.Default) { recorder.record(15_000, MutableStateFlow(false)).collect() }
        delay(500)
        job.cancel()
        job.join()
        // A second recording only works if the first AudioRecord was released.
        val events = withTimeout(5000) { recorder.record(300, MutableStateFlow(false)).toList() }
        assertTrue(events.last() is RecorderEvent.Finished)
    }

    @Test
    fun player_playsAndReturns() = runBlocking {
        val start = System.nanoTime()
        withTimeout(2000) { ClipPlayer().play(FloatArray(7200), 24000) }
        assertTrue((System.nanoTime() - start) / 1_000_000 < 2000)
    }

    @Test
    fun player_cancelStopsPromptly() = runBlocking {
        val job = launch(Dispatchers.Default) { ClipPlayer().play(FloatArray(5 * 24000), 24000) }
        delay(200)
        val t0 = System.nanoTime()
        job.cancel()
        job.join()
        assertTrue("cancel took ${(System.nanoTime() - t0) / 1_000_000} ms", (System.nanoTime() - t0) / 1_000_000 < 500)
    }
}
