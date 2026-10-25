package com.hinz.ideamap.data

import androidx.room.*
import kotlinx.coroutines.flow.Flow

enum class RecordingStatus { RECORDING, RECORDED, INTERRUPTED }
object RecordingRules {
    fun completed(bytes: Long, error: String?): RecordingStatus =
        if (bytes > 0 && error == null) RecordingStatus.RECORDED else RecordingStatus.INTERRUPTED
}
class Converters {
    @TypeConverter fun encode(value: RecordingStatus) = value.name
    @TypeConverter fun decode(value: String) = RecordingStatus.valueOf(value)
}
@Entity(tableName = "sessions")
data class Session(
    @PrimaryKey val id: String,
    val createdAt: Long,
    val audioPath: String,
    val sampleRate: Int,
    val durationMs: Long = 0,
    val status: RecordingStatus = RecordingStatus.RECORDING,
    val errorMessage: String? = null,
    val channels: Int = 1,
    val bitsPerSample: Int = 16,
)
@Dao
interface SessionDao {
    @Query("SELECT * FROM sessions ORDER BY createdAt DESC") fun observeAll(): Flow<List<Session>>
    @Query("SELECT * FROM sessions WHERE status = 'RECORDING'") suspend fun unfinished(): List<Session>
    @Insert suspend fun insert(session: Session)
    @Update suspend fun update(session: Session)
    @Query("DELETE FROM sessions WHERE id = :id AND status != 'RECORDING'") suspend fun delete(id: String): Int
    @Query("SELECT * FROM sessions WHERE id = :id") suspend fun get(id: String): Session?
}
@Database(entities = [Session::class], version = 1, exportSchema = true)
@TypeConverters(Converters::class)
abstract class IdeaMapDatabase : RoomDatabase() { abstract fun sessions(): SessionDao }
