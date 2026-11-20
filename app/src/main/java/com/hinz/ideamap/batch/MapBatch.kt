package com.hinz.ideamap.batch

import com.hinz.ideamap.cleanup.CleanupResult
import com.hinz.ideamap.data.Session
import com.hinz.ideamap.data.TranscriptionStatus
import com.hinz.ideamap.redaction.RedactionDraft
import com.hinz.ideamap.redaction.SelectedTranscript
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal enum class BatchStep { TRANSCRIBE, SCAN }

internal enum class BatchStage(val label: String) {
    NEEDS_TRANSCRIPTION("Needs transcription"),
    TRANSCRIBING("Transcribing"),
    TRANSCRIPTION_RETRY("Transcription needs a retry"),
    NO_SPEECH("No transcript text"),
    REVIEW_TRANSCRIPT("Review and save transcript"),
    NEEDS_SCAN("Needs privacy scan"),
    SCANNING("Scanning locally"),
    SCAN_RETRY("Privacy scan needs a retry"),
    REVIEW_PREVIEW("Review privacy preview"),
    QUEUED("Queued for Gemini"),
    SENDING("Sending to Gemini"),
    SEND_RETRY("Send needs review or retry"),
    MAP_READY("Map ready");

    fun step(allowRetry: Boolean): BatchStep? = when (this) {
        NEEDS_TRANSCRIPTION -> BatchStep.TRANSCRIBE
        NEEDS_SCAN -> BatchStep.SCAN
        TRANSCRIPTION_RETRY -> BatchStep.TRANSCRIBE.takeIf { allowRetry }
        SCAN_RETRY -> BatchStep.SCAN.takeIf { allowRetry }
        else -> null
    }

    val openMapTab get() = this in setOf(REVIEW_PREVIEW, QUEUED, SENDING, SEND_RETRY, MAP_READY)
}

internal fun batchStage(session: Session, cleanup: CleanupResult?, draft: RedactionDraft?): BatchStage {
    when (draft?.state) {
        "SUCCEEDED" -> return BatchStage.MAP_READY
        "QUEUED" -> return BatchStage.QUEUED
        "SENDING" -> return BatchStage.SENDING
        "FAILED", "INTERRUPTED" -> return BatchStage.SEND_RETRY
        "SCANNING" -> return BatchStage.SCANNING
    }
    when (session.transcriptionStatus) {
        TranscriptionStatus.NOT_STARTED -> return BatchStage.NEEDS_TRANSCRIPTION
        TranscriptionStatus.RUNNING -> return BatchStage.TRANSCRIBING
        TranscriptionStatus.CANCELLED, TranscriptionStatus.INTERRUPTED, TranscriptionStatus.FAILED ->
            return BatchStage.TRANSCRIPTION_RETRY
        TranscriptionStatus.DONE -> Unit
    }
    if (session.rawTranscript.isNullOrBlank()) return BatchStage.NO_SPEECH
    val selected = runCatching { SelectedTranscript.text(session.rawTranscript, cleanup) }.getOrNull()
        ?: return BatchStage.REVIEW_TRANSCRIPT
    if (draft?.source != selected) return BatchStage.NEEDS_SCAN
    return when (draft.state) {
        "PREVIEW" -> BatchStage.REVIEW_PREVIEW
        "SCAN_FAILED" -> BatchStage.SCAN_RETRY
        else -> BatchStage.NEEDS_SCAN
    }
}

/** A failed recording never prevents a different recording from being prepared. */
internal suspend fun prepareBatch(
    ids: List<String>,
    allowRetry: Boolean,
    stage: suspend (String) -> BatchStage?,
    execute: suspend (String, BatchStep) -> Unit,
    onFailure: (String, Exception) -> Unit,
) {
    for (id in ids.distinct()) {
        currentCoroutineContext().ensureActive()
        try {
            val step = stage(id)?.step(allowRetry) ?: continue
            currentCoroutineContext().ensureActive()
            execute(id, step)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            onFailure(id, e)
        }
    }
}
