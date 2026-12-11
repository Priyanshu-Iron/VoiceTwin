package com.voicetwin

import android.app.Application
import android.content.ComponentCallbacks2
import androidx.work.Configuration
import com.voicetwin.engine.api.EngineHost
import com.voicetwin.models.work.ModelsWorkerFactory
import dagger.Lazy
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

@HiltAndroidApp
class VoiceTwinApp : Application(), Configuration.Provider {
    @Inject lateinit var modelsWorkerFactory: ModelsWorkerFactory
    @Inject lateinit var engineHost: Lazy<EngineHost>

    // WorkManager's default initializer is removed in the manifest so this config is used.
    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setWorkerFactory(modelsWorkerFactory).build()

    /** Frees the loaded voice engine (hundreds of MB) when the app is backgrounded or memory is low. */
    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) engineHost.get().trim()
    }
}
