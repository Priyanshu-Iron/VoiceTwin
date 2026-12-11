package com.voicetwin.voices

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.voicetwin.engine.api.Lang
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MigrationTest {
    private val name = "migration-test.db"

    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), VoiceDb::class.java)

    @Test
    fun v1ToV2_keepsTakes_promptsNull() = runBlocking {
        helper.createDatabase(name, 1).apply {
            execSQL("INSERT INTO voices (id, name, createdAt, consentVerified) VALUES ('v1', 'Old', 1, 1)")
            for (l in listOf("HI", "EN")) {
                execSQL(
                    "INSERT INTO takes (voiceId, lang, refPath, refText, asrText, consentSentence, consentCer, speakerSim, snrDb, speechSec, rawPath) " +
                        "VALUES ('v1', '$l', '/r_$l.wav', 'text $l', 'asr', 'c', 0.1, NULL, 30, 5, '/raw_$l.wav')"
                )
            }
            close()
        }
        helper.runMigrationsAndValidate(name, 2, true).close()

        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.databaseBuilder(ctx, VoiceDb::class.java, name).build()
        try {
            val v = db.voiceDao().observe().first().single()
            assertEquals(2, v.takes.size)
            assertTrue(v.takes.all { it.promptPath == null && it.promptText == null })
            assertEquals("text HI", v.takes.first { it.lang == Lang.HI.name }.refText)
        } finally {
            db.close()
            ctx.deleteDatabase(name)
        }
    }
}
