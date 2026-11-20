package com.hinz.ideamap.batch

import com.hinz.ideamap.IdeaMapApp
import com.hinz.ideamap.cleanup.CleanupBus
import com.hinz.ideamap.cleanup.CleanupController
import com.hinz.ideamap.models.ModelCatalog
import com.hinz.ideamap.stt.TranscriptionBus
import com.hinz.ideamap.stt.TranscriptionController
import kotlinx.coroutines.flow.first

internal class BatchLocalModels(
    private val app: IdeaMapApp,
    private val transcriber: TranscriptionController,
    private val scanner: CleanupController,
) {
    val privacyModel get() = ModelCatalog.privacyModel(
        app.getSharedPreferences("local-models", 0).getString(ModelCatalog.privacyPreference, null)
    )

    suspend fun stage(id: String): BatchStage? {
        val session = app.repository.get(id) ?: return null
        return batchStage(session, app.cleanup.get(id), app.redactions.dao.get(id))
    }

    suspend fun execute(id: String, step: BatchStep) {
        when (step) {
            BatchStep.TRANSCRIBE -> {
                transcriber.start(id)
                val stopped = TranscriptionBus.state.first { !it.busy || it.sessionId != id }
                if (stage(id) in setOf(BatchStage.NEEDS_TRANSCRIPTION, BatchStage.TRANSCRIPTION_RETRY))
                    error(stopped.error ?: "Transcription could not start. Try this recording again.")
            }
            BatchStep.SCAN -> {
                val model = privacyModel
                check(app.models.ready(model)) { "Download the selected privacy model in Local models first." }
                scanner.start(id, model.id, redaction = true)
                val stopped = CleanupBus.state.first { !it.busy || it.id != id }
                if (stage(id) != BatchStage.REVIEW_PREVIEW)
                    error(app.redactions.dao.get(id)?.error ?: stopped.message ?: "Privacy scan could not start. Try this recording again.")
            }
        }
    }
}
