package com.voicetwin.tts

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The voice Android's system TTS speaks with (only the voice id is stored). */
interface ActiveVoice {
    val id: String?
    val changes: StateFlow<String?>
    fun set(id: String?)
}

@Singleton
class ActiveVoiceStore @Inject constructor(@ApplicationContext ctx: Context) : ActiveVoice {
    private val prefs = ctx.getSharedPreferences("system_tts", Context.MODE_PRIVATE)
    private val state = MutableStateFlow(prefs.getString(KEY, null))
    /** Read from storage each time, so every instance (service, screens, tests) agrees. */
    override val id: String? get() = prefs.getString(KEY, null)
    override val changes: StateFlow<String?> = state.asStateFlow()

    override fun set(id: String?) {
        prefs.edit().apply { if (id == null) remove(KEY) else putString(KEY, id) }.commit()
        state.value = id
    }

    private companion object {
        const val KEY = "active_voice"
    }
}
