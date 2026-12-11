package com.voicetwin.background

import android.app.ActivityManager
import android.content.Context
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.voicetwin.MainActivity
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** The real foreground service: held work starts it in the foreground, released work stops it. */
@RunWith(AndroidJUnit4::class)
class WorkServiceTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private val keep = EntryPointAccessors.fromApplication(ctx, BackgroundEntryPoint::class.java).keepAlive()
    private val main = InstrumentationRegistry.getInstrumentation()
    private lateinit var scenario: ActivityScenario<MainActivity>

    // A foreground service may only be started while the app is on screen.
    @Before fun open() { scenario = ActivityScenario.launch(MainActivity::class.java) }

    @After fun close() {
        main.runOnMainSync { keep.release(Work.SPEAKING); keep.release(Work.CHECKING_TAKE) }
        scenario.close()
    }

    @Suppress("DEPRECATION") // getRunningServices still lists the caller's own services
    private fun foreground(): Boolean = ctx.getSystemService(ActivityManager::class.java).getRunningServices(50)
        .any { it.service.className == WorkService::class.java.name && it.foreground }

    private fun waitFor(what: String, check: () -> Boolean) {
        val until = System.currentTimeMillis() + 5_000
        while (!check()) {
            assertTrue("timed out waiting for $what", System.currentTimeMillis() < until)
            Thread.sleep(50)
        }
    }

    @Test
    fun speaking_runsInTheForeground_untilReleased() {
        main.runOnMainSync { keep.hold(Work.SPEAKING, "Speaking with Test", "Sentence 1 of 2") }
        waitFor("foreground service") { foreground() }
        main.runOnMainSync { keep.hold(Work.SPEAKING, "Speaking with Test", "Sentence 2 of 2") }
        main.runOnMainSync { keep.release(Work.SPEAKING) }
        waitFor("service to stop") { !foreground() }
    }

    @Test
    fun checkingATake_runsInTheForeground_untilReleased() {
        main.runOnMainSync { keep.hold(Work.CHECKING_TAKE, "Checking your Hindi take") }
        waitFor("foreground service") { foreground() }
        main.runOnMainSync { keep.release(Work.CHECKING_TAKE) }
        waitFor("service to stop") { !foreground() }
    }

    @Test
    fun stopOnTheNotification_reachesTheSpeaker_andEndsTheService() = runBlocking {
        main.runOnMainSync { keep.hold(Work.SPEAKING, "Speaking with Test", null) }
        waitFor("foreground service") { foreground() }
        // Subscribed before Stop is tapped (runs up to its first suspension right here).
        val stopped = async(start = CoroutineStart.UNDISPATCHED) { withTimeout(5_000) { keep.stopRequests.first() } }
        main.runOnMainSync { keep.requestStop() }
        stopped.await()
        waitFor("service to stop") { !foreground() }
    }
}
