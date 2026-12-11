package com.voicetwin.models.di

import android.content.Context
import androidx.work.WorkManager
import com.voicetwin.models.DownloadLauncher
import com.voicetwin.models.HttpDownloader
import com.voicetwin.models.Manifest
import com.voicetwin.models.ModelRepository
import com.voicetwin.models.PackDownloadRunner
import com.voicetwin.models.PackImporter
import com.voicetwin.models.PackInstaller
import com.voicetwin.models.work.WorkManagerLauncher
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.io.File
import java.util.concurrent.TimeUnit
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import okhttp3.OkHttpClient

@Module
@InstallIn(SingletonComponent::class)
object ModelsModule {
    private fun modelsRoot(ctx: Context) = File(ctx.filesDir, "models")
    private fun stagingRoot(ctx: Context) = File(ctx.filesDir, "staging")

    @Provides @Singleton
    fun manifest(): Manifest = Manifest.load()

    @Provides @Singleton
    fun okHttp(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    @Provides @Singleton
    fun installer(@ApplicationContext ctx: Context) = PackInstaller(modelsRoot(ctx))

    @Provides @Singleton
    fun runner(@ApplicationContext ctx: Context, manifest: Manifest, client: OkHttpClient, installer: PackInstaller) =
        PackDownloadRunner(manifest, HttpDownloader(client), installer, File(ctx.cacheDir, "dl"), stagingRoot(ctx))

    @Provides @Singleton
    fun launcher(@ApplicationContext ctx: Context): DownloadLauncher = WorkManagerLauncher(WorkManager.getInstance(ctx))

    @Provides @Singleton
    fun repository(
        @ApplicationContext ctx: Context,
        manifest: Manifest,
        installer: PackInstaller,
        launcher: DownloadLauncher,
    ) = ModelRepository(
        manifest, modelsRoot(ctx), installer, PackImporter(manifest, installer, stagingRoot(ctx)), launcher,
        CoroutineScope(SupervisorJob() + Dispatchers.Default),
    )
}
