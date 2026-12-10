package com.voicetwin

import android.app.Application
import androidx.work.Configuration
import com.voicetwin.models.work.ModelsWorkerFactory
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

@HiltAndroidApp
class VoiceTwinApp : Application(), Configuration.Provider {
    @Inject lateinit var modelsWorkerFactory: ModelsWorkerFactory

    // WorkManager's default initializer is removed in the manifest so this config is used.
    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setWorkerFactory(modelsWorkerFactory).build()
}
