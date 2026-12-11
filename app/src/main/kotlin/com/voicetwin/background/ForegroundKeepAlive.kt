package com.voicetwin.background

import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * [KeepAlive] through [WorkService]: the first [hold] starts the service, which shows [current] as
 * its notification and stops itself once nothing is held.
 */
@Singleton
class ForegroundKeepAlive @Inject constructor(@ApplicationContext private val context: Context) : KeepAlive {
    data class Notice(val work: Work, val title: String, val text: String?)

    private val _current = MutableStateFlow<Notice?>(null)
    val current: StateFlow<Notice?> = _current.asStateFlow()
    private val stops = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    override val stopRequests: Flow<Unit> = stops

    override fun hold(work: Work, title: String, text: String?) {
        val wasIdle = _current.value == null
        _current.value = Notice(work, title, text)
        if (wasIdle) startService()
    }

    override fun release(work: Work) = _current.update { if (it?.work == work) null else it }

    /** Stop tapped on the speaking or playing notification. */
    fun requestStop() {
        stops.tryEmit(Unit)
        release(Work.SPEAKING)
        release(Work.PLAYING)
    }

    private fun startService() {
        try {
            ContextCompat.startForegroundService(context, Intent(context, WorkService::class.java))
        } catch (e: IllegalStateException) {
            // Not allowed from the background (Android 12+): the work still runs while the app is open.
            Log.w(TAG, "background service not started: ${e.javaClass.simpleName}")
        }
    }

    private companion object {
        const val TAG = "KeepAlive"
    }
}
