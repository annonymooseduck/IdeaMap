package com.hinz.ideamap.cleanup

import androidx.room.*
import com.hinz.ideamap.data.Session
import kotlinx.coroutines.flow.Flow

@Entity(tableName="cleanup", foreignKeys=[ForeignKey(entity=Session::class,parentColumns=["id"],childColumns=["sessionId"],onDelete=ForeignKey.CASCADE)])
data class CleanupResult(@PrimaryKey val sessionId:String, val status:String="READY", val model:String="",
    val input:String="", val cleanText:String="", val completedChunks:Int=0, val totalChunks:Int=0,
    val elapsedMs:Long=0, val memoryKb:Long=0, val batteryStart:Int?=null, val batteryEnd:Int?=null, val error:String?=null, val reviewNotes:String?=null, val rejectedPreview:String?=null, @ColumnInfo(defaultValue="'CPU'") val backend:String="CPU", val backendNote:String?=null, @ColumnInfo(defaultValue="'Standard'") val sectionMode:String="Standard")
@Dao interface CleanupDao {
    @Query("SELECT * FROM cleanup") fun observe():Flow<List<CleanupResult>>
    @Query("SELECT * FROM cleanup WHERE sessionId=:id") suspend fun get(id:String):CleanupResult?
    @Insert(onConflict=OnConflictStrategy.REPLACE) suspend fun save(value:CleanupResult)
    @Query("UPDATE cleanup SET status='INTERRUPTED', error='Cleanup was interrupted. Raw transcript and saved draft are kept. Retry or use raw transcript.' WHERE status='RUNNING'") suspend fun recover():Int
}
