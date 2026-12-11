package com.voicetwin.background

import dagger.Binds
import dagger.Module
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
interface BackgroundModule {
    @Binds fun keepAlive(impl: ForegroundKeepAlive): KeepAlive
}

/** The app's [ForegroundKeepAlive] outside injection (instrumented tests). */
@EntryPoint
@InstallIn(SingletonComponent::class)
interface BackgroundEntryPoint {
    fun keepAlive(): ForegroundKeepAlive
}
