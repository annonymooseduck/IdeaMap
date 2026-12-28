package com.hinz.ideamap.data

import androidx.room.*
import kotlinx.coroutines.flow.Flow

enum class TranscriptionStatus { NOT_STARTED, RUNNING, DONE, CANCELLED, INTERRUPTED, FAILED }
enum class RecordingStatus { RECORDING, RECORDED, INTERRUPTED }
object RecordingRules {
    fun completed(bytes: Long, error: String?): RecordingStatus =
        if (bytes > 0 && error == null) RecordingStatus.RECORDED else RecordingStatus.INTERRUPTED
}
class Converters {
    @TypeConverter fun encodeTranscription(value: TranscriptionStatus) = value.name
    @TypeConverter fun decodeTranscription(value: String) = TranscriptionStatus.valueOf(value)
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
    val rawTranscript: String? = null,
    @ColumnInfo(defaultValue = "'NOT_STARTED'") val transcriptionStatus: TranscriptionStatus = TranscriptionStatus.NOT_STARTED,
    @ColumnInfo(defaultValue = "0") val transcribedFrames: Long = 0,
    val transcriptionError: String? = null,
    val transcriptionModel: String? = null,
    @ColumnInfo(defaultValue = "0") val transcriptionMs: Long = 0,
    @ColumnInfo(defaultValue = "0") val transcriptionMemoryKb: Long = 0,
    val transcriptionBatteryStart: Int? = null,
    val transcriptionBatteryEnd: Int? = null,
    val name: String? = null,
)
@Dao
interface SessionDao {
    @Query("SELECT * FROM sessions ORDER BY createdAt DESC") fun observeAll(): Flow<List<Session>>
    @Query("SELECT * FROM sessions WHERE status = 'RECORDING'") suspend fun unfinished(): List<Session>
    @Insert suspend fun insert(session: Session)
    @Query("UPDATE sessions SET name = :name WHERE id = :id AND status != 'RECORDING'") suspend fun rename(id: String, name: String?): Int
    @Update suspend fun update(session: Session)
    @Query("DELETE FROM sessions WHERE id = :id AND status != 'RECORDING' AND transcriptionStatus != 'RUNNING'") suspend fun delete(id: String): Int
    @Query("SELECT * FROM sessions WHERE id = :id") suspend fun get(id: String): Session?
    @Query("UPDATE sessions SET transcriptionStatus = 'RUNNING', transcriptionError = NULL, transcriptionModel = :model, transcriptionBatteryStart = COALESCE(transcriptionBatteryStart, :battery) WHERE id = :id AND status != 'RECORDING' AND durationMs > 0 AND transcriptionStatus NOT IN ('RUNNING', 'DONE')")
    suspend fun claimTranscription(id: String, model: String, battery: Int?): Int
    @Query("UPDATE sessions SET rawTranscript = :text, transcribedFrames = :frames, transcriptionMs = :elapsed, transcriptionMemoryKb = :memoryKb, transcriptionBatteryEnd = :battery WHERE id = :id AND transcriptionStatus = 'RUNNING'")
    suspend fun saveTranscript(id: String, text: String, frames: Long, elapsed: Long, memoryKb: Long, battery: Int?): Int
    @Query("UPDATE sessions SET transcriptionStatus = :state, transcriptionError = :error WHERE id = :id AND transcriptionStatus = 'RUNNING'")
    suspend fun endTranscription(id: String, state: TranscriptionStatus, error: String?): Int
    @Query("UPDATE sessions SET transcriptionStatus = 'INTERRUPTED', transcriptionError = 'Transcription was interrupted. Resume to continue from the saved section.' WHERE transcriptionStatus = 'RUNNING'")
    suspend fun recoverTranscriptions(): Int
}
@Database(entities = [Session::class, SyntheticTest::class, com.hinz.ideamap.cleanup.CleanupResult::class, com.hinz.ideamap.redaction.RedactionDraft::class, com.hinz.ideamap.merge.MapMergeRevision::class, RecordingFolder::class, RecordingFolderMembership::class], version = 11, exportSchema = true)
@TypeConverters(Converters::class)
abstract class IdeaMapDatabase : RoomDatabase() { abstract fun merges(): com.hinz.ideamap.merge.MapMergeDao; abstract fun redactions(): com.hinz.ideamap.redaction.RedactionDao; abstract fun cleanup(): com.hinz.ideamap.cleanup.CleanupDao; abstract fun sessions(): SessionDao; abstract fun folders(): RecordingFolderDao; abstract fun syntheticTests(): SyntheticTestDao }
