package com.voicetwin.detector

import com.voicetwin.audio.Pcm
import com.voicetwin.safety.AppId
import com.voicetwin.safety.WatermarkResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DetectorViewModelTest {
    private val main = StandardTestDispatcher()

    @Before fun setUp() = Dispatchers.setMain(main)
    @After fun tearDown() = Dispatchers.resetMain()

    private class FakeBackend : DetectorBackend {
        var missing = emptyList<String>()
        var pcm: Pcm? = Pcm(FloatArray(16_000), 16_000)
        var result = WatermarkResult(0.98f, AppId.VALUE)
        val decoded = mutableListOf<String>()
        override fun missingPacks() = missing
        override suspend fun decode(uri: String): Pcm { decoded += uri; return pcm ?: throw IllegalArgumentException("bad file") }
        override suspend fun detect(pcm: Pcm) = result
    }

    private val backend = FakeBackend()

    @Test
    fun voiceTwinFile_showsLikely() = runTest(main) {
        val vm = DetectorViewModel(backend)
        vm.check("content://a"); advanceUntilIdle()
        val r = vm.ui.value as DetectPhase.Result
        assertEquals(Verdict.VOICETWIN, r.verdict)
        assertEquals(98, r.percent)
        assertEquals(listOf("content://a"), backend.decoded)
    }

    @Test
    fun cleanFile_showsNotFound() = runTest(main) {
        backend.result = WatermarkResult(0.01f, 0x1234)
        val vm = DetectorViewModel(backend)
        vm.check("content://a"); advanceUntilIdle()
        assertEquals(Verdict.NONE, (vm.ui.value as DetectPhase.Result).verdict)
    }

    @Test
    fun otherWatermark_showsOther() = runTest(main) {
        backend.result = WatermarkResult(0.95f, 0x1234)
        val vm = DetectorViewModel(backend)
        vm.check("content://a"); advanceUntilIdle()
        assertEquals(Verdict.OTHER, (vm.ui.value as DetectPhase.Result).verdict)
    }

    @Test
    fun decodeError_showsFailed() = runTest(main) {
        backend.pcm = null
        val vm = DetectorViewModel(backend)
        vm.check("content://a"); advanceUntilIdle()
        assertEquals(DetectPhase.Failed("Could not read this audio file."), vm.ui.value)
    }

    @Test
    fun silentOrEmptyFile_showsFailed() = runTest(main) {
        backend.pcm = Pcm(FloatArray(0), 16_000)
        val vm = DetectorViewModel(backend)
        vm.check("content://a"); advanceUntilIdle()
        assertEquals(DetectPhase.Failed("This file has no audio."), vm.ui.value)
    }

    @Test
    fun missingPack_showsMissing() = runTest(main) {
        backend.missing = listOf("audioseal")
        val vm = DetectorViewModel(backend)
        vm.check("content://a"); advanceUntilIdle()
        assertEquals(DetectPhase.MissingModels(listOf("audioseal")), vm.ui.value)
        assertTrue(backend.decoded.isEmpty())
    }

    @Test
    fun startsIdle_andShowsChecking() = runTest(main) {
        val vm = DetectorViewModel(backend)
        assertEquals(DetectPhase.Idle, vm.ui.value)
        vm.check("content://a")
        assertEquals(DetectPhase.Checking, vm.ui.value)
        advanceUntilIdle()
    }
}
