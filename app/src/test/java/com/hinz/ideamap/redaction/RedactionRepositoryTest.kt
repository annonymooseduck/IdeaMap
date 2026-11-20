package com.hinz.ideamap.redaction

import com.hinz.ideamap.gemini.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.junit.Assert.*
import org.junit.Test

private class DraftDao:RedactionDao {
    var row:RedactionDraft?=null
    override fun observe():Flow<List<RedactionDraft>> = flowOf(emptyList())
    override suspend fun get(id:String)=row?.takeIf{it.sessionId==id}
    override suspend fun insert(value:RedactionDraft):Long {if(row!=null)return -1;row=value;return 1}
    override suspend fun restart(id:String,revision:String,source:String,preview:String,mapping:String,scanModel:String):Int {
        val r=row?:return 0;if(r.attemptedAt!=null || r.state=="SCANNING")return 0
        row=r.copy(revision=revision,source=source,preview=preview,mappingJson=mapping,state="SCANNING",scanModel=scanModel);return 1
    }
    override suspend fun scanned(id:String,revision:String,preview:String,mapping:String):Int {
        val r=row?:return 0;if(r.revision!=revision || r.state!="SCANNING" || r.attemptedAt!=null)return 0
        row=r.copy(preview=preview,mappingJson=mapping,state="PREVIEW");return 1
    }
    override suspend fun scanFailed(id:String,error:String):Int {row=row?.copy(state="SCAN_FAILED",error=error);return 1}
    override suspend fun edit(id:String,revision:String,next:String,preview:String,mapping:String):Int {
        val r=row?:return 0;if(r.revision!=revision || r.state!="PREVIEW" || r.attemptedAt!=null)return 0
        row=r.copy(revision=next,preview=preview,mappingJson=mapping);return 1
    }
    override suspend fun claim(id:String,revision:String,time:Long,model:String):Int {
        val r=row?:return 0;if(r.revision!=revision || r.state!="PREVIEW" || r.attemptedAt!=null)return 0
        row=r.copy(state="SENDING",attemptedAt=time,model=model);return 1
    }
    override suspend fun finish(id:String,state:String,json:String?,warnings:String?,error:String?):Int {
        val r=row?:return 0;if(r.state!="SENDING")return 0
        row=r.copy(state=state,resultJson=json,warnings=warnings,error=error);return 1
    }
    override suspend fun recoverResult(id:String,revision:String,original:String,next:String,json:String,warnings:String?):Int {
        val r=row?:return 0;if(r.sessionId!=id || r.revision!=revision || r.state!="FAILED" || r.attemptedAt==null || r.resultJson!=original)return 0
        row=r.copy(state="SUCCEEDED",revision=next,resultJson=json,warnings=warnings,error=null);return 1
    }
    override suspend fun retry(id:String,revision:String,next:String):Int {
        val r=row?:return 0;if(r.revision!=revision || r.state !in listOf("FAILED","INTERRUPTED"))return 0
        row=r.copy(revision=next,state="PREVIEW",attemptedAt=null,error=null);return 1
    }
    override suspend fun invalidate(id:String):Int {val r=row?:return 0;if(r.state!="PREVIEW" || r.attemptedAt!=null)return 0;row=r.copy(state="SCAN_FAILED");return 1}
    override suspend fun enqueue(id:String,revision:String,model:String):Int {val r=row?:return 0;if(r.state!="PREVIEW" || r.revision!=revision || r.attemptedAt!=null)return 0;row=r.copy(state="QUEUED",model=model);return 1}
    override suspend fun claimQueued(id:String,revision:String,time:Long):Int {val r=row?:return 0;if(r.state!="QUEUED" || r.revision!=revision)return 0;row=r.copy(state="SENDING",attemptedAt=time);return 1}
    override suspend fun requeue(id:String,revision:String,error:String):Int {val r=row?:return 0;if(r.state!="FAILED" || r.revision!=revision)return 0;row=r.copy(state="QUEUED",error=error);return 1}
    override suspend fun cancelQueued(id:String,revision:String,next:String):Int {val r=row?:return 0;if(r.state!="QUEUED" || r.revision!=revision)return 0;row=r.copy(state="SCAN_FAILED",revision=next);return 1}
    override suspend fun queued()=listOfNotNull(row?.takeIf{it.state=="QUEUED"})
    override suspend fun explainInterrupted(id:String,revision:String,error:String):Int {val r=row?:return 0;if(r.revision!=revision || r.state!="INTERRUPTED")return 0;row=r.copy(error=error);return 1}
    override suspend fun deleteMap(id:String,revision:String,next:String):Int {val r=row?:return 0;if(r.revision!=revision || r.state!="SUCCEEDED")return 0;row=r.copy(state="PREVIEW",revision=next,attemptedAt=null,resultJson=null,warnings=null,error=null);return 1}
    override suspend fun recoverSends():Int {if(row?.state=="SENDING")row=row!!.copy(state="INTERRUPTED");return 1}
    override suspend fun recoverScans():Int {if(row?.state=="SCANNING")row=row!!.copy(state="SCAN_FAILED");return 1}
}
private class Prefs:GeminiPreferences {var saved:String?="fictional-key";override fun key()=saved;override fun model()="gemini-test"}
private class Notes:NoteGateway {
    var result=validMap();var calls=0;var text="";var failure=false;var gate:CompletableDeferred<Unit>?=null
    override suspend fun generateNote(note:ApprovedNote,model:String,key:String):String {calls++;text=note.text;gate?.await();if(failure)error("network");return result}
}
class RedactionRepositoryTest {
    private class Fixture {
        val dao=DraftDao();val prefs=Prefs();val gateway=Notes();var source="Maya uses maya@example.org for fictional plans."
        val repo=RedactionRepository(dao,{source},prefs,gateway)
        suspend fun prepare():PreviewApproval {val r=repo.begin("s","local-test");repo.complete(r,listOf(EntityMention("Maya","PERSON")));return approval()}
        fun approval()=dao.row!!.let{PreviewApproval(it.sessionId,it.revision,it.preview,"gemini-test")}
    }
    @Test fun preparationHasNoNetworkAndSendUsesOnlyPreview()=runBlocking {
        val f=Fixture();val a=f.prepare();assertEquals(0,f.gateway.calls)
        f.repo.send(a);assertEquals(1,f.gateway.calls);assertEquals(a.text,f.gateway.text)
        assertFalse(f.gateway.text.contains("Maya"));assertFalse(f.gateway.text.contains("maya@example.org"))
        assertEquals("SUCCEEDED",f.dao.row!!.state)
    }
    @Test fun manualEditInvalidatesOldApproval()=runBlocking {
        val f=Fixture();val a=f.prepare();f.repo.hide("s",a.revision,"fictional plans")
        try{f.repo.send(a);fail()}catch(_:IllegalStateException){}
        assertEquals(0,f.gateway.calls);assertNotEquals(a.revision,f.dao.row!!.revision)
    }
    @Test fun changedSourceAndChangedPreviewBlocked()=runBlocking {
        val f=Fixture();val a=f.prepare()
        try{f.repo.send(a.copy(text="different"));fail()}catch(_:IllegalStateException){}
        f.source="new source"
        try{f.repo.send(a);fail()}catch(_:IllegalStateException){}
        assertEquals(0,f.gateway.calls);assertNull(f.dao.row!!.attemptedAt)
    }
    @Test fun noKeyOrIncompleteScanCannotSend()=runBlocking {
        val f=Fixture();f.repo.begin("s","local")
        try{f.repo.send(f.approval());fail()}catch(_:IllegalStateException){}
        f.dao.recoverScans();val a=f.prepare();f.prefs.saved=null
        try{f.repo.send(a);fail()}catch(_:IllegalStateException){}
        assertEquals(0,f.gateway.calls);assertNull(f.dao.row!!.attemptedAt)
    }
    @Test fun failureAndRestartNeverRepeatRequest()=runBlocking {
        val f=Fixture();val a=f.prepare();f.gateway.failure=true;f.repo.send(a)
        f.dao.recoverSends()
        try{f.repo.send(a);fail()}catch(_:IllegalStateException){}
        try{f.repo.begin("s","local");fail()}catch(_:IllegalStateException){}
        assertEquals(1,f.gateway.calls);assertNotNull(f.dao.row!!.attemptedAt)
    }
    @Test fun explicitRetryRequiresFreshApproval()=runBlocking {
        val f=Fixture();val old=f.prepare();f.gateway.failure=true;f.repo.send(old)
        f.repo.retry("s",old.revision)
        try{f.repo.send(old);fail()}catch(_:IllegalStateException){}
        f.gateway.failure=false;f.repo.send(f.approval());assertEquals(2,f.gateway.calls)
    }
    @Test fun removeManualHidingPreservesAutomaticNames()=runBlocking {
        val f=Fixture();f.prepare();f.repo.hide("s",f.dao.row!!.revision,"fictional plans")
        f.repo.removeManual("s",f.dao.row!!.revision,"[PRIVATE_1]")
        assertTrue(f.dao.row!!.preview.contains("fictional plans"));assertFalse(f.dao.row!!.preview.contains("Maya"))
    }
    @Test fun savingInvalidatesEvenIdenticalSource()=runBlocking {
        val f=Fixture();val old=f.prepare();f.dao.invalidate("s")
        try{f.repo.send(old);fail()}catch(_:IllegalStateException){}
        assertEquals(0,f.gateway.calls)
    }
    @Test fun invalidResultIsRetainedWithValidationReason()=runBlocking {
        val f=Fixture();val a=f.prepare();f.gateway.result="{}";f.repo.send(a)
        assertEquals("FAILED",f.dao.row!!.state)
        assertEquals("{}",f.dao.row!!.resultJson)
        assertTrue(f.dao.row!!.error!!.contains("map validation: Missing or invalid title."))
        assertEquals(1,f.gateway.calls)
    }
    @Test fun freshSendGroundsQuestionsButLegacyRecoveryKeepsExistingQuestionIndices()=runBlocking {
        val f=Fixture();f.source="Maya has a garden. We need to decide who waters it.";val a=f.prepare()
        val raw=org.json.JSONObject(validMap()).put("gaps",org.json.JSONArray()
            .put(org.json.JSONObject().put("about_node","n1").put("question","Which tools should we buy?"))
            .put(org.json.JSONObject().put("about_node","n1").put("question","We need to decide who waters it."))).toString()
        f.gateway.result=raw;f.repo.send(a)
        assertEquals("SUCCEEDED",f.dao.row!!.state);assertEquals(1,f.gateway.calls)
        assertEquals(1,org.json.JSONObject(f.dao.row!!.resultJson!!).getJSONArray("gaps").length())
        f.dao.row=f.dao.row!!.copy(state="FAILED",resultJson=raw)
        f.repo.recoverSavedResult("s",f.dao.row!!.revision)
        assertEquals(2,org.json.JSONObject(f.dao.row!!.resultJson!!).getJSONArray("gaps").length())
        assertEquals(1,f.gateway.calls)
    }
    @Test fun freshSendCorrectsTiersWithoutAnotherApiRequest()=runBlocking {
        val f=Fixture();val approval=f.prepare()
        val raw=org.json.JSONObject(validMap())
        raw.getJSONArray("nodes").getJSONObject(1).put("tier",3)
        f.gateway.result=raw.toString();f.repo.send(approval)
        assertEquals("SUCCEEDED",f.dao.row!!.state);assertEquals(1,f.gateway.calls)
        assertEquals(1,org.json.JSONObject(f.dao.row!!.resultJson!!).getJSONArray("nodes").getJSONObject(1).getInt("tier"))
    }
    private suspend fun failedTierFixture():Fixture {
        val f=Fixture();f.prepare()
        val result=org.json.JSONObject(validMap())
        result.getJSONArray("nodes").getJSONObject(1).put("tier",3)
        f.dao.row=f.dao.row!!.copy(state="FAILED",attemptedAt=123L,model="gemini-test",resultJson=result.toString(),error="old tier error")
        f.prefs.saved=null // Local recovery must work without an API key.
        return f
    }
    @Test fun savedTierFailureRecoversWithoutTransportOrChangingApprovedNote()=runBlocking {
        val f=failedTierFixture();val before=f.dao.row!!
        f.repo.recoverSavedResult("s",before.revision)
        val after=f.dao.row!!
        assertEquals("SUCCEEDED",after.state);assertNull(after.error)
        assertEquals(1,org.json.JSONObject(after.resultJson!!).getJSONArray("nodes").getJSONObject(1).getInt("tier"))
        assertEquals(before.source,after.source);assertEquals(before.preview,after.preview);assertEquals(before.mappingJson,after.mappingJson)
        assertEquals(before.attemptedAt,after.attemptedAt);assertEquals(before.model,after.model)
        assertTrue(after.warnings!!.contains("recalculated"));assertNotEquals(before.revision,after.revision)
        assertEquals(0,f.gateway.calls)
        try{f.repo.recoverSavedResult("s",before.revision);fail()}catch(_:IllegalStateException){}
        assertEquals(after,f.dao.row)
    }
    @Test fun invalidSavedResponseIsKeptAndChangedTranscriptCannotRecover()=runBlocking {
        val f=failedTierFixture()
        f.dao.row=f.dao.row!!.copy(resultJson="{}")
        val invalid=f.dao.row!!
        try{f.repo.recoverSavedResult("s",invalid.revision);fail()}catch(e:IllegalStateException){assertTrue(e.message!!.contains("could not be recovered"))}
        assertEquals(invalid,f.dao.row)
        val g=failedTierFixture();val before=g.dao.row!!;g.source="Changed transcript"
        try{g.repo.recoverSavedResult("s",before.revision);fail()}catch(_:IllegalStateException){}
        assertEquals(before,g.dao.row);assertEquals(0,g.gateway.calls)
    }
    @Test fun changedPlaceholderAndStaleRevisionCannotBeRecovered()=runBlocking {
        val f=failedTierFixture();val before=f.dao.row!!
        try{f.repo.recoverSavedResult("s","stale revision");fail()}catch(_:IllegalStateException){}
        assertEquals(before,f.dao.row)
        val result=org.json.JSONObject(before.resultJson!!).put("summary","Unapproved [PERSON_99]").toString()
        f.dao.row=before.copy(resultJson=result);val invalid=f.dao.row
        try{f.repo.recoverSavedResult("s",before.revision);fail()}catch(_:IllegalStateException){}
        assertEquals(invalid,f.dao.row);assertEquals(0,f.gateway.calls)
        f.dao.row=before.copy(state="SENDING")
        try{f.repo.recoverSavedResult("s",before.revision);fail()}catch(_:IllegalStateException){}
        assertEquals("SENDING",f.dao.row!!.state)
    }
    @Test fun apiFailurePreservesActionableReason()=runBlocking {
        val f=Fixture();val repo=RedactionRepository(f.dao,{f.source},f.prefs,object:NoteGateway {
            override suspend fun generateNote(note:ApprovedNote,model:String,key:String):String {throw GeminiFailure("Google's quota or rate limit was reached.")}
        })
        val a=f.prepare();repo.send(a)
        assertTrue(f.dao.row!!.error!!.contains("quota or rate limit"));assertNull(f.dao.row!!.resultJson)
    }
    @Test fun queuedSendUsesApprovedModelAndCannotSendTwice()=runBlocking {
        val f=Fixture();val a=f.prepare();assertEquals(1,f.dao.enqueue("s",a.revision,a.model))
        f.repo.send(a,queued=true);assertEquals("SUCCEEDED",f.dao.row!!.state)
        try{f.repo.send(a,queued=true);fail()}catch(_:IllegalStateException){}
        assertEquals(1,f.gateway.calls)
    }
    @Test fun queuedSourceChangeIsBlockedBeforeTransport()=runBlocking {
        val f=Fixture();val a=f.prepare();f.dao.enqueue("s",a.revision,a.model);f.source="changed"
        try{f.repo.send(a,queued=true);fail()}catch(_:IllegalStateException){}
        assertEquals(0,f.gateway.calls)
    }
    @Test fun dnsFailureIsPersistedAsSafeToRetryWithoutUncertainDelivery()=runBlocking {
        val f=Fixture();val a=f.prepare()
        val repo=RedactionRepository(f.dao,{f.source},f.prefs,object:NoteGateway {
            override suspend fun generateNote(note:ApprovedNote,model:String,key:String):String {throw java.net.UnknownHostException("fictional host")}
        })
        repo.send(a)
        val error=f.dao.row!!.error!!
        assertTrue(error.contains("No API request was sent."))
        assertFalse(error.contains("Delivery to Google may have occurred"))
        assertTrue(com.hinz.ideamap.queue.QueuePolicy.retryable(error))
        assertNull(f.dao.row!!.resultJson)
    }
    @Test fun deletingSavedMapKeepsPreviewAndRequiresNewApproval()=runBlocking {
        val f=Fixture();val a=f.prepare();f.repo.send(a)
        val key=f.dao.row!!.mappingJson
        f.repo.deleteMap("s",a.revision)
        assertNull(f.dao.row!!.resultJson);assertNull(f.dao.row!!.attemptedAt)
        assertEquals(key,f.dao.row!!.mappingJson);assertEquals(a.text,f.dao.row!!.preview)
        assertEquals(1,f.gateway.calls)
        try{f.repo.send(a);fail()}catch(_:IllegalStateException){}
        f.repo.send(f.approval());assertEquals(2,f.gateway.calls)
    }
    @Test fun deletingMapCannotResetActiveSend()=runBlocking {
        val f=Fixture();val a=f.prepare();f.dao.enqueue("s",a.revision,a.model);f.dao.claimQueued("s",a.revision,1)
        try{f.repo.deleteMap("s",a.revision);fail()}catch(_:IllegalStateException){}
        assertEquals("SENDING",f.dao.row!!.state)
    }
    @Test fun duplicateTapAndCancellationAreTerminal()=runBlocking {
        val f=Fixture();val a=f.prepare();f.gateway.gate=CompletableDeferred()
        val job=launch(start=CoroutineStart.UNDISPATCHED){f.repo.send(a)}
        try{f.repo.send(a);fail()}catch(_:IllegalStateException){}
        job.cancelAndJoin()
        assertEquals(1,f.gateway.calls);assertEquals("INTERRUPTED",f.dao.row!!.state)
    }
}
