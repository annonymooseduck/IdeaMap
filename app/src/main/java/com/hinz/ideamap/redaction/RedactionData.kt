package com.hinz.ideamap.redaction

import androidx.room.*
import com.hinz.ideamap.data.Session
import kotlinx.coroutines.flow.Flow

@Entity(tableName="redactions",foreignKeys=[ForeignKey(entity=Session::class,parentColumns=["id"],childColumns=["sessionId"],onDelete=ForeignKey.CASCADE)])
data class RedactionDraft(@PrimaryKey val sessionId:String,val revision:String,val source:String,
    val preview:String,val mappingJson:String,val state:String="SCANNING",val scanModel:String="",
    val model:String="",val attemptedAt:Long?=null,val resultJson:String?=null,val warnings:String?=null,val error:String?=null)
@Dao interface RedactionDao {
    @Query("SELECT * FROM redactions") fun observe():Flow<List<RedactionDraft>>
    @Query("SELECT * FROM redactions WHERE sessionId=:id") suspend fun get(id:String):RedactionDraft?
    @Insert(onConflict=OnConflictStrategy.IGNORE) suspend fun insert(value:RedactionDraft):Long
    @Query("UPDATE redactions SET revision=:revision, source=:source, preview=:preview, mappingJson=:mapping, state='SCANNING', scanModel=:scanModel, error=NULL WHERE sessionId=:id AND attemptedAt IS NULL AND state!='SCANNING'")
    suspend fun restart(id:String,revision:String,source:String,preview:String,mapping:String,scanModel:String):Int
    @Query("UPDATE redactions SET preview=:preview, mappingJson=:mapping, state='PREVIEW', error=NULL WHERE sessionId=:id AND revision=:revision AND state='SCANNING' AND attemptedAt IS NULL")
    suspend fun scanned(id:String,revision:String,preview:String,mapping:String):Int
    @Query("UPDATE redactions SET state='SCAN_FAILED', error=:error WHERE sessionId=:id AND state='SCANNING' AND attemptedAt IS NULL") suspend fun scanFailed(id:String,error:String):Int
    @Query("UPDATE redactions SET revision=:next, preview=:preview, mappingJson=:mapping WHERE sessionId=:id AND revision=:revision AND state='PREVIEW' AND attemptedAt IS NULL")
    suspend fun edit(id:String,revision:String,next:String,preview:String,mapping:String):Int
    @Query("UPDATE redactions SET state='SENDING', attemptedAt=:time, model=:model, error=NULL WHERE sessionId=:id AND revision=:revision AND state='PREVIEW' AND attemptedAt IS NULL")
    suspend fun claim(id:String,revision:String,time:Long,model:String):Int
    @Query("UPDATE redactions SET state=:state,resultJson=:json,warnings=:warnings,error=:error WHERE sessionId=:id AND state='SENDING'")
    suspend fun finish(id:String,state:String,json:String?,warnings:String?,error:String?):Int
    @Query("UPDATE redactions SET state='SUCCEEDED',revision=:next,resultJson=:json,warnings=:warnings,error=NULL WHERE sessionId=:id AND revision=:revision AND state='FAILED' AND attemptedAt IS NOT NULL AND resultJson=:original")
    suspend fun recoverResult(id:String,revision:String,original:String,next:String,json:String,warnings:String?):Int
    @Query("UPDATE redactions SET state='PREVIEW', revision=:next, attemptedAt=NULL, error=NULL WHERE sessionId=:id AND revision=:revision AND state IN ('FAILED','INTERRUPTED')")
    suspend fun retry(id:String,revision:String,next:String):Int
    @Query("UPDATE redactions SET state='SCAN_FAILED', attemptedAt=NULL, error='Transcript saved. Rebuild the preview before sending.' WHERE sessionId=:id AND ((attemptedAt IS NULL AND state='PREVIEW') OR state='QUEUED')")
    suspend fun invalidate(id:String):Int
    @Query("UPDATE redactions SET state='QUEUED',model=:model,error=NULL WHERE sessionId=:id AND revision=:revision AND state='PREVIEW' AND attemptedAt IS NULL")
    suspend fun enqueue(id:String,revision:String,model:String):Int
    @Query("UPDATE redactions SET state='SENDING',attemptedAt=:time,error=NULL WHERE sessionId=:id AND revision=:revision AND state='QUEUED'")
    suspend fun claimQueued(id:String,revision:String,time:Long):Int
    @Query("UPDATE redactions SET state='QUEUED',error=:error WHERE sessionId=:id AND revision=:revision AND state='FAILED'")
    suspend fun requeue(id:String,revision:String,error:String):Int
    @Query("UPDATE redactions SET state='SCAN_FAILED',attemptedAt=NULL,revision=:next,error='Queue cancelled. Prepare and approve again.' WHERE sessionId=:id AND revision=:revision AND state='QUEUED'")
    suspend fun cancelQueued(id:String,revision:String,next:String):Int
    @Query("UPDATE redactions SET error=:error WHERE sessionId=:id AND revision=:revision AND state='INTERRUPTED'")
    suspend fun explainInterrupted(id:String,revision:String,error:String):Int
    @Query("UPDATE redactions SET state='PREVIEW',revision=:next,attemptedAt=NULL,resultJson=NULL,warnings=NULL,error=NULL WHERE sessionId=:id AND revision=:revision AND state='SUCCEEDED'")
    suspend fun deleteMap(id:String,revision:String,next:String):Int
    @Query("SELECT * FROM redactions WHERE state='QUEUED'") suspend fun queued():List<RedactionDraft>
    @Query("UPDATE redactions SET state='INTERRUPTED',error='Send interrupted. Delivery to Google is uncertain; no repeat request is allowed for this recording.' WHERE state='SENDING'") suspend fun recoverSends():Int
    @Query("UPDATE redactions SET state='SCAN_FAILED',error='Local scan interrupted. Prepare the preview again.' WHERE state='SCANNING'") suspend fun recoverScans():Int
}
