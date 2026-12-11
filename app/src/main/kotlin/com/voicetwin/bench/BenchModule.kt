package com.voicetwin.bench

import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
abstract class BenchModule {
    @Binds abstract fun env(e: AndroidBenchEnv): BenchEnv
    @Binds abstract fun exporter(e: FileBenchExporter): BenchExporter
    @Binds abstract fun device(d: AndroidDeviceInfo): DeviceInfo

    companion object {
        @Provides fun cases(): List<@JvmSuppressWildcards BenchCase> = BenchCases.defaults()
    }
}
