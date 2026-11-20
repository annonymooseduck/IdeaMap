package com.hinz.ideamap.render

import android.content.Intent
import android.widget.TextView
import androidx.room.Room
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.hinz.ideamap.IdeaMapApp
import com.hinz.ideamap.R
import com.hinz.ideamap.data.*
import com.hinz.ideamap.gemini.GeminiPreferences
import com.hinz.ideamap.redaction.*
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class SavedMapRecoveryDeviceTest {
    @Test fun roomRecoveryUsesCompareAndSetWithoutAKeyOrTransport() = runBlocking {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val db=Room.inMemoryDatabaseBuilder(context,IdeaMapDatabase::class.java).build()
        try {
            val source="A fictional note."
            db.sessions().insert(Session("recovery-fixture",0,"no-audio",16000,status=RecordingStatus.RECORDED))
            val nodes=JSONArray()
            repeat(4) { i -> nodes.put(JSONObject().put("id","n$i").put("label","Node $i").put("detail","")
                .put("parent_id",if(i==0)JSONObject.NULL else "n${i-1}").put("tier",if(i==3)2 else i)
                .put("tags",JSONArray()).put("source_quote",source)) }
            val raw=JSONObject().put("title","Fictional tree").put("summary",source).put("nodes",nodes)
                .put("cross_links",JSONArray()).put("gaps",JSONArray()).put("suggested_layout","outline").toString()
            val before=RedactionDraft("recovery-fixture","original",source,source,"{}",state="FAILED",attemptedAt=123,resultJson=raw,error="tier mismatch")
            val dao=db.redactions();dao.insert(before)
            val repo=RedactionRepository(dao,{source},object:GeminiPreferences {
                override fun key():String?=error("Recovery must not read the API key")
                override fun model()="gemini-test"
            },object:NoteGateway {
                override suspend fun generateNote(note:ApprovedNote,model:String,key:String):String=error("Recovery must not use transport")
            })
            repo.recoverSavedResult(before.sessionId,before.revision)
            val after=checkNotNull(dao.get(before.sessionId))
            assertEquals("SUCCEEDED",after.state);assertNull(after.error)
            assertEquals(3,JSONObject(after.resultJson!!).getJSONArray("nodes").getJSONObject(3).getInt("tier"))
            assertEquals(before.attemptedAt,after.attemptedAt);assertEquals(before.mappingJson,after.mappingJson)
            assertEquals(0,dao.recoverResult(before.sessionId,before.revision,raw,"stale",raw,null))
            assertEquals(after,dao.get(before.sessionId))
        } finally { db.close() }
    }

    @Test fun recoverLatestRetainedTierFailureAndOpenItOffline() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("recoverLatestTierFailure")=="true")
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val app=context.applicationContext as IdeaMapApp;app.ready.await()
        val sessions=app.repository.sessions.first().associateBy{it.id}
        val target=app.redactions.drafts.first().filter { it.state=="FAILED" && it.attemptedAt!=null &&
            it.resultJson!=null && it.error?.contains("Tier does not match parent")==true }
            .maxByOrNull{sessions[it.sessionId]?.createdAt?:0}
        assumeTrue("No retained tier failure on this phone",target!=null)
        val before=checkNotNull(target)
        val session=app.repository.get(before.sessionId);val cleanup=app.cleanup.get(before.sessionId)
        app.redactions.recoverSavedResult(before.sessionId,before.revision)
        val after=checkNotNull(app.redactions.dao.get(before.sessionId))
        assertEquals("SUCCEEDED",after.state);assertNull(after.error)
        assertEquals(before.source,after.source);assertEquals(before.preview,after.preview)
        assertEquals(before.mappingJson,after.mappingJson);assertEquals(before.attemptedAt,after.attemptedAt)
        assertEquals(before.model,after.model);assertEquals(session,app.repository.get(before.sessionId))
        assertEquals(cleanup,app.cleanup.get(before.sessionId))
        val nodes=JSONObject(after.resultJson!!).getJSONArray("nodes")
        val original=JSONObject(before.resultJson!!)
        for(i in 0 until nodes.length())original.getJSONArray("nodes").getJSONObject(i).put("tier",nodes.getJSONObject(i).getInt("tier"))
        assertEquals(original.toString(),JSONObject(after.resultJson).toString())
        ActivityScenario.launch<MindMapActivity>(Intent(context,MindMapActivity::class.java)
            .putExtra(MindMapActivity.SESSION_ID,before.sessionId)).use { scenario ->
            fun ready() {
                var text="";val until=System.currentTimeMillis()+25000
                while(System.currentTimeMillis()<until) {
                    scenario.onActivity{text=it.findViewById<TextView>(R.id.map_status).text.toString()}
                    if(text.startsWith("Offline map"))return
                    if(text.startsWith("MAP_"))break
                    Thread.sleep(100)
                }
                fail("Recovered map did not render: $text")
            }
            ready();scenario.recreate();ready()
        }
        assertEquals(after,app.redactions.dao.get(before.sessionId))
        val maxDepth=(0 until nodes.length()).maxOf{nodes.getJSONObject(it).getInt("tier")}
        println("LOCAL_MAP_RECOVERY nodes=${nodes.length()}; maxDepth=$maxDepth; requestRecordedUnchanged=true; reopenedOffline=true")
    }
}
