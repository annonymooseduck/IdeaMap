package com.hinz.ideamap.cleanup

import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class ReviewedDraftSaverTest {
    @Test fun saveOutlivesUiAndExcludesDoubleTap() = runBlocking {
        val appJob = SupervisorJob()
        val appScope = CoroutineScope(appJob + Dispatchers.Unconfined)
        val uiJob = Job()
        val uiScope = CoroutineScope(uiJob + Dispatchers.Unconfined)
        val gate = CompletableDeferred<Unit>()
        var stored: CleanupResult? = null
        var busy = false
        val saver = ReviewedDraftSaver(appScope, { gate.await(); "raw" }, { stored = it },
            { if(busy) false else { busy=true;true } }, { busy=false })
        val started = CompletableDeferred<Job>()
        uiScope.launch { started.complete(saver.save("id", "raw", "draft", "reviewed")!!); awaitCancellation() }
        val job = started.await()
        assertTrue(saver.state.value.saving)
        assertNull(saver.save("id", "raw", "other", "other"))
        uiJob.cancel() // disposing a screen does not own/cancel the application job
        gate.complete(Unit);job.join()
        assertEquals("draft", stored?.cleanText)
        assertEquals("local-repetition-v1", stored?.model)
        assertEquals(0L, stored?.elapsedMs)
        assertFalse(busy);assertFalse(saver.state.value.saving)
        appJob.cancel()
    }
    @Test fun writeFailureIsVisibleAndRetryWorks() = runBlocking {
        var fail = true;var releases=0
        val saver=ReviewedDraftSaver(this,{"raw"},{if(fail) error("disk")},{true},{releases++})
        saver.save("id","raw","draft","notes")!!.join()
        assertNotNull(saver.state.value.error)
        fail=false;saver.save("id","raw","draft","notes")!!.join()
        assertNull(saver.state.value.error);assertEquals(2,releases)
    }
    @Test fun changedOrDeletedTranscriptCannotOverwriteDraft() = runBlocking {
        var writes=0
        val saver=ReviewedDraftSaver(this,{null},{writes++},{true},{})
        saver.save("id","raw","draft","notes")!!.join()
        assertEquals(0,writes);assertNotNull(saver.state.value.error)
    }
}
