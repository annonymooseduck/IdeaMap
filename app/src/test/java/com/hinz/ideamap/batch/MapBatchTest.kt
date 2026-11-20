package com.hinz.ideamap.batch

import com.hinz.ideamap.cleanup.CleanupResult
import com.hinz.ideamap.data.RecordingStatus
import com.hinz.ideamap.data.Session
import com.hinz.ideamap.data.TranscriptionStatus
import com.hinz.ideamap.redaction.RedactionDraft
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class MapBatchTest {
    private val note = Session("note", 0L, "note.wav", 16000, 1000, RecordingStatus.RECORDED,
        rawTranscript = "A fictional garden needs chairs.", transcriptionStatus = TranscriptionStatus.DONE)
    private val reviewed = CleanupResult("note", status = "RAW", input = note.rawTranscript!!)
    private val preview = RedactionDraft("note", "revision", note.rawTranscript!!, "A fictional garden needs chairs.",
        "{}", state = "PREVIEW")

    @Test fun transcriptionAndPrivacyReviewAreSeparateStages() {
        assertEquals(BatchStage.NEEDS_TRANSCRIPTION, batchStage(note.copy(transcriptionStatus = TranscriptionStatus.NOT_STARTED), null, null))
        assertEquals(BatchStage.NO_SPEECH, batchStage(note.copy(rawTranscript = ""), null, null))
        assertEquals(BatchStage.REVIEW_TRANSCRIPT, batchStage(note, null, preview))
        assertEquals(BatchStage.NEEDS_SCAN, batchStage(note, reviewed, preview.copy(source = "Old transcript")))
        assertEquals(BatchStage.REVIEW_PREVIEW, batchStage(note, reviewed, preview))
        assertNull(BatchStage.REVIEW_PREVIEW.step(allowRetry = true))
    }

    @Test fun approvalAndRetryStatesNeverStartLocalPreparation() {
        for ((state, expected) in mapOf(
            "QUEUED" to BatchStage.QUEUED, "SENDING" to BatchStage.SENDING,
            "FAILED" to BatchStage.SEND_RETRY, "INTERRUPTED" to BatchStage.SEND_RETRY,
            "SUCCEEDED" to BatchStage.MAP_READY,
        )) {
            val stage = batchStage(note, reviewed, preview.copy(state = state, attemptedAt = 1L))
            assertEquals(expected, stage)
            assertNull(stage.step(allowRetry = true))
            assertTrue(stage.openMapTab)
        }
    }

    @Test fun processesSequentiallyAndSkipsUnapprovedPreviewsAndEarlierFailures() = runBlocking {
        val entered = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        val events = mutableListOf<String>()
        val job = launch {
            prepareBatch(listOf("first", "ready", "failed", "second", "first"), allowRetry = false, stage = {
                when (it) {
                    "first" -> BatchStage.NEEDS_SCAN
                    "ready" -> BatchStage.REVIEW_PREVIEW
                    "failed" -> BatchStage.TRANSCRIPTION_RETRY
                    else -> BatchStage.NEEDS_TRANSCRIPTION
                }
            }, execute = { id, step ->
                events += "$id:$step"
                if (id == "first") {
                    entered.complete(Unit)
                    finish.await()
                    error("Scan failed")
                }
            }, onFailure = { id, e -> events += "$id:" + e.message })
        }
        entered.await()
        assertEquals(listOf("first:SCAN"), events)
        finish.complete(Unit)
        job.join()
        assertEquals(listOf("first:SCAN", "first:Scan failed", "second:TRANSCRIBE"), events)
    }

    @Test fun retryOnlyProcessesRequestedNoteAndCancellationDoesNotLaunchNextNote() = runBlocking {
        val events = mutableListOf<String>()
        prepareBatch(listOf("retry"), allowRetry = true, stage = { BatchStage.SCAN_RETRY },
            execute = { id, step -> events.add("$id:$step"); Unit }, onFailure = { _, e -> throw e })
        assertEquals(listOf("retry:SCAN"), events)
        val entered = CompletableDeferred<Unit>()
        val job = launch {
            prepareBatch(listOf("current", "next"), allowRetry = false, stage = { BatchStage.NEEDS_SCAN }, execute = { id, _ ->
                events += id
                entered.complete(Unit)
                CompletableDeferred<Unit>().await()
            }, onFailure = { _, e -> throw e })
        }
        entered.await()
        job.cancelAndJoin()
        assertEquals(listOf("retry:SCAN", "current"), events)
    }
}
