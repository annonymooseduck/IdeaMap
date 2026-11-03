package com.hinz.ideamap.cleanup

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

data class ReviewSaveState(val sessionId: String? = null, val saving: Boolean = false, val error: String? = null)

/** Owned by the application: removing a Compose item must not cancel a database save. */
class ReviewedDraftSaver(
    private val scope: CoroutineScope,
    private val readRaw: suspend (String) -> String?,
    private val write: suspend (CleanupResult) -> Unit,
    private val claim: (String) -> Boolean,
    private val release: () -> Unit
) {
    private val mutableState = MutableStateFlow(ReviewSaveState())
    val state = mutableState.asStateFlow()

    fun save(id: String, raw: String, draft: String, notes: String): Job? {
        if (state.value.saving || !claim(id)) return null
        mutableState.value = ReviewSaveState(id, saving = true)
        return scope.launch {
            var error: String? = null
            try {
                check(readRaw(id) == raw) { "Transcript changed" }
                write(CleanupResult(id, status = "DONE", model = "local-repetition-v1", input = raw,
                    cleanText = draft, reviewNotes = notes, backend = "Local rules · no model",
                    sectionMode = "Reviewed repetitions"))
            } catch (e: CancellationException) {
                error = "Saving was interrupted. Please retry."
                throw e
            } catch (_: Exception) {
                error = "Could not save the reviewed draft. Your previous draft is kept. Please retry."
            } finally {
                mutableState.value = ReviewSaveState(id, error = error)
                release()
            }
        }
    }
}
