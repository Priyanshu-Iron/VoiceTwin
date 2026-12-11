package com.voicetwin.voices

import androidx.room.AutoMigration
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Relation
import androidx.room.RoomDatabase
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "voices")
data class VoiceEntity(
    @PrimaryKey val id: String,
    val name: String,
    val createdAt: Long,
    val consentVerified: Boolean,
)

@Entity(
    tableName = "takes",
    primaryKeys = ["voiceId", "lang"],
    foreignKeys = [ForeignKey(VoiceEntity::class, ["id"], ["voiceId"], onDelete = ForeignKey.CASCADE)],
)
data class TakeEntity(
    val voiceId: String,
    val lang: String,
    val refPath: String,
    val refText: String,
    val asrText: String,
    val consentSentence: String,
    val consentCer: Float,
    val speakerSim: Float?,
    val snrDb: Float,
    val speechSec: Float,
    val rawPath: String,
    /** Engine prompt slice (v2); null for takes saved before the prompt crop. */
    val promptPath: String? = null,
    val promptText: String? = null,
)

data class VoiceWithTakes(
    @Embedded val voice: VoiceEntity,
    @Relation(parentColumn = "id", entityColumn = "voiceId") val takes: List<TakeEntity>,
)

@Dao
abstract class VoiceDao {
    @Transaction
    @Query("SELECT * FROM voices ORDER BY createdAt DESC")
    abstract fun observe(): Flow<List<VoiceWithTakes>>

    @Query("SELECT id FROM voices")
    abstract suspend fun ids(): List<String>

    @Insert protected abstract suspend fun insertVoice(v: VoiceEntity)

    @Insert protected abstract suspend fun insertTakes(t: List<TakeEntity>)

    @Query("SELECT * FROM takes WHERE voiceId = :id AND lang = :lang")
    abstract suspend fun take(id: String, lang: String): TakeEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun upsertTake(t: TakeEntity)

    @Transaction
    open suspend fun insert(v: VoiceEntity, takes: List<TakeEntity>) {
        insertVoice(v)
        insertTakes(takes)
    }

    @Query("DELETE FROM takes WHERE voiceId = :id") protected abstract suspend fun deleteTakes(id: String)

    @Query("DELETE FROM voices WHERE id = :id") protected abstract suspend fun deleteVoice(id: String)

    @Transaction
    open suspend fun delete(id: String) {
        deleteTakes(id)
        deleteVoice(id)
    }
}

@Database(
    entities = [VoiceEntity::class, TakeEntity::class],
    version = 2,
    exportSchema = true,
    autoMigrations = [AutoMigration(from = 1, to = 2)],
)
abstract class VoiceDb : RoomDatabase() {
    abstract fun voiceDao(): VoiceDao
}
