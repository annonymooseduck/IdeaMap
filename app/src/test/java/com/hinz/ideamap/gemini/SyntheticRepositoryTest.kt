package com.hinz.ideamap.gemini

import com.hinz.ideamap.data.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.junit.Assert.*
import org.junit.Test

private class FakeTests : SyntheticTestDao {
 val rows=linkedMapOf<String,SyntheticTest>(); private val state=MutableStateFlow<List<SyntheticTest>>(emptyList())
 private fun publish() { state.value=rows.values.toList() }
 override fun observe(): Flow<List<SyntheticTest>> = state
 override suspend fun get(id:String)=rows[id]
 override suspend fun insert(test:SyntheticTest) { rows[test.id]=test; publish() }
 override suspend fun claim(id:String):Int { val row=rows[id]?:return 0; if(row.status!="READY")return 0; rows[id]=row.copy(status="SENDING");publish();return 1 }
 override suspend fun finish(id:String,status:String,json:String?,warnings:String?,error:String?):Int {
   val row=rows[id]?:return 0; if(row.status!="SENDING") return 0
   rows[id]=row.copy(status=status,resultJson=json,warnings=warnings,error=error);publish();return 1
 }
 override suspend fun recover():Int { var n=0; rows.toMap().forEach { (id,r)->if(r.status=="SENDING"){rows[id]=r.copy(status="INTERRUPTED");n++} };publish();return n }
 override suspend fun delete(id:String):Int { if(rows[id]?.status=="SENDING")return 0; val removed=rows.remove(id);publish();return if(removed==null)0 else 1 }
}
private class Preferences : GeminiPreferences { var saved:String?="fake-test-key"; override fun key()=saved; override fun model()=GeminiClient.DEFAULT_MODEL }
private class Gateway : SyntheticGateway {
 var calls=0; var output=validMap(); var fail=false; var gate:CompletableDeferred<Unit>?=null
 override suspend fun generate(fixtureId:String,model:String,key:String):String { calls++;gate?.await();if(fail)throw GeminiFailure("Quota reached");return output }
}
class SyntheticRepositoryTest {
 @Test fun successCachedAndNeverResent() = runBlocking {
  val dao=FakeTests();val gateway=Gateway();val repo=SyntheticRepository(dao,Preferences(),gateway)
  val id=repo.create("garden-v1");repo.send(id);repo.send(id)
  assertEquals(1,gateway.calls);assertEquals("SUCCEEDED",dao.rows[id]!!.status);assertNotNull(dao.rows[id]!!.resultJson)
 }
 @Test fun failureTerminalAndInputRetained() = runBlocking {
  val dao=FakeTests();val gateway=Gateway().apply{fail=true};val repo=SyntheticRepository(dao,Preferences(),gateway)
  val id=repo.create("garden-v1");repo.send(id);repo.send(id)
  assertEquals(1,gateway.calls);assertEquals("FAILED",dao.rows[id]!!.status);assertEquals(SyntheticFixtures.get("garden-v1").text,dao.rows[id]!!.inputText)
 }
 @Test fun invalidOutputKeptButNotAccepted() = runBlocking {
  val dao=FakeTests();val gateway=Gateway().apply{output="bad map"};val repo=SyntheticRepository(dao,Preferences(),gateway)
  val id=repo.create("garden-v1");repo.send(id)
  assertEquals("INVALID",dao.rows[id]!!.status);assertEquals("bad map",dao.rows[id]!!.resultJson)
 }
 @Test fun missingKeyDoesNotClaimOrSend() = runBlocking {
  val dao=FakeTests();val gateway=Gateway();val repo=SyntheticRepository(dao,Preferences().apply{saved=null},gateway)
  val id=repo.create("garden-v1");try{repo.send(id);fail()}catch(_:IllegalStateException){}
  assertEquals(0,gateway.calls);assertEquals("READY",dao.rows[id]!!.status)
 }
 @Test fun modifiedRealTextCannotReachGateway() = runBlocking {
  val dao=FakeTests();val gateway=Gateway();val repo=SyntheticRepository(dao,Preferences(),gateway)
  val id=repo.create("garden-v1");dao.rows[id]=dao.rows[id]!!.copy(inputText="Private actual transcript")
  try{repo.send(id);fail()}catch(_:IllegalStateException){}
  assertEquals(0,gateway.calls)
 }
 @Test fun recoveryDoesNotResendUnknownDelivery() = runBlocking {
  val dao=FakeTests();val gateway=Gateway();val repo=SyntheticRepository(dao,Preferences(),gateway)
  val id=repo.create("garden-v1");dao.claim(id);repo.recover();repo.send(id)
  assertEquals("INTERRUPTED",dao.rows[id]!!.status);assertEquals(0,gateway.calls)
 }
 @Test fun duplicateTapAndDeleteWhileSendingBlocked() = runBlocking {
  val dao=FakeTests();val gateway=Gateway().apply{gate=CompletableDeferred()};val repo=SyntheticRepository(dao,Preferences(),gateway)
  val id=repo.create("garden-v1");val job=launch(start=CoroutineStart.UNDISPATCHED){repo.send(id)}
  try{repo.send(id);fail()}catch(_:IllegalStateException){}
  try{repo.delete(id);fail()}catch(_:IllegalStateException){}
  gateway.gate!!.complete(Unit);job.join();assertEquals(1,gateway.calls)
 }
 @Test fun cancellationIsTerminal() = runBlocking {
  val dao=FakeTests();val gateway=Gateway().apply{gate=CompletableDeferred()};val repo=SyntheticRepository(dao,Preferences(),gateway)
  val id=repo.create("garden-v1");val job=launch(start=CoroutineStart.UNDISPATCHED){repo.send(id)}
  job.cancelAndJoin();repo.send(id);assertEquals("INTERRUPTED",dao.rows[id]!!.status);assertEquals(1,gateway.calls)
 }
}
