package com.voicetwin.voices.di

import android.content.Context
import androidx.room.Room
import com.voicetwin.voices.VoiceDb
import com.voicetwin.voices.VoiceRepository
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.io.File
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

@Module
@InstallIn(SingletonComponent::class)
object VoicesModule {
    @Provides @Singleton
    fun db(@ApplicationContext ctx: Context): VoiceDb =
        Room.databaseBuilder(ctx, VoiceDb::class.java, "voices.db").build()

    @Provides @Singleton
    fun repository(@ApplicationContext ctx: Context, db: VoiceDb): VoiceRepository =
        VoiceRepository(db, File(ctx.filesDir, "voices").apply { mkdirs() }).also { repo ->
            CoroutineScope(SupervisorJob() + Dispatchers.IO).launch { repo.cleanup() }
        }
}
