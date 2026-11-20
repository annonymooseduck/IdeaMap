package com.hinz.ideamap.ui

import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.hinz.ideamap.IdeaMapApp
import com.hinz.ideamap.MainActivity
import com.hinz.ideamap.cleanup.CleanupBus
import com.hinz.ideamap.cleanup.CleanupController
import com.hinz.ideamap.models.ModelCatalog
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Opt-in local diagnostic for the owner's reported failure; never approves or sends. */
class FailedPreviewDiagnostic {
    @Test fun scanLatestUnsentPreviewWithDownloadedSmallModel() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("scanLatestSmallPreview")=="true")
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val app=context.applicationContext as IdeaMapApp;app.ready.await()
        check(app.models.ready(ModelCatalog.small)){"Download 1.7B first"}
        val session=app.repository.sessions.first().first()
        val before=checkNotNull(app.redactions.dao.get(session.id))
        check(before.attemptedAt==null && before.state in listOf("PREVIEW","SCAN_FAILED")){"Latest note is not an unsent preview; no scan started"}
        val cleanup=app.cleanup.get(session.id)
        val started=android.os.SystemClock.elapsedRealtime()
        var peak=android.os.Debug.getPss()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { CleanupController(it).start(session.id,ModelCatalog.small.id,redaction=true) }
            val deadline=System.currentTimeMillis()+180000
            while(CleanupBus.state.value.busy && System.currentTimeMillis()<deadline){
                peak=maxOf(peak,android.os.Debug.getPss());delay(250)
            }
            if(CleanupBus.state.value.busy){scenario.onActivity{CleanupController(it).stop()};error("Local scan timed out; stop requested; nothing sent")}
        }
        val after=checkNotNull(app.redactions.dao.get(session.id))
        println("SMALL_PRIVACY_SCAN state=${after.state}; model=${after.scanModel}; attempted=${after.attemptedAt!=null}; elapsedMs=${android.os.SystemClock.elapsedRealtime()-started}; sampledPssMB=${peak/1024}")
        assertEquals("PREVIEW",after.state);assertEquals(ModelCatalog.small.id,after.scanModel)
        assertNotEquals(before.revision,after.revision);assertNull(after.attemptedAt)
        assertEquals(session,app.repository.get(session.id));assertEquals(cleanup,app.cleanup.get(session.id))
    }
    @Test fun retryFailedFiveMinutePreviewLocally() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("retryFailedPreview") == "true")
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as IdeaMapApp
        app.ready.await()
        val candidates = app.repository.sessions.first().filter { it.durationMs in 314000L..316000L }.filter {
            val draft = app.redactions.dao.get(it.id)
            draft?.state == "SCAN_FAILED" && draft.attemptedAt == null
        }
        check(candidates.size == 1) { "Expected one unsent failed 5:15 preview; found ${candidates.size}. No scan started." }
        val session = candidates.single()
        val draft = checkNotNull(app.redactions.dao.get(session.id))
        val model = ModelCatalog.cleanup.single { it.id == draft.scanModel }
        check(app.models.ready(model)) { "The previous scan model is not downloaded." }
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { CleanupController(it).start(session.id, model.id, redaction=true) }
            val deadline = System.currentTimeMillis() + 300000
            var last = ""
            while (CleanupBus.state.value.busy && System.currentTimeMillis() < deadline) {
                val progress = CleanupBus.state.value.message.orEmpty()
                if (progress != last) { InstrumentationRegistry.getInstrumentation().sendStatus(2,android.os.Bundle().apply { putString("stream",progress + "\n") }); last = progress }
                delay(1000)
            }
            if (CleanupBus.state.value.busy) {
                scenario.onActivity { CleanupController(it).stop() }
                error("Local scan exceeded diagnostic time limit; stop requested. Nothing approved or sent.")
            }
            val after = checkNotNull(app.redactions.dao.get(session.id))
            assertNull("No send attempt",after.attemptedAt)
            assertEquals("Transcript unchanged",session.rawTranscript,app.repository.get(session.id)?.rawTranscript)
            println("Local diagnostic status: ${after.state}; model: ${model.id}; error: ${after.error ?: "none"}")
            assertEquals(after.error,"PREVIEW",after.state)
        }
    }
}
