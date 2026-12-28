package com.hinz.ideamap.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal data class RecordingDeletionResult(val removed: Set<String>, val failures: Map<String, String>)
internal data class RecordingDeletionState(
    val busy: Boolean = false,
    val result: RecordingDeletionResult? = null,
)

/** Runs an explicitly confirmed selection in application scope, one recording at a time. */
internal class RecordingDeletion(
    private val scope: CoroutineScope,
    private val deleteRecording: suspend (String) -> Unit,
) {
    private val mutableState = MutableStateFlow(RecordingDeletionState())
    val state = mutableState.asStateFlow()

    @Synchronized
    fun start(ids: List<String>): Boolean {
        val snapshot = ids.distinct()
        if (snapshot.isEmpty() || mutableState.value.busy) return false
        mutableState.value = RecordingDeletionState(busy = true)
        scope.launch {
            val removed = mutableSetOf<String>()
            val failures = mutableMapOf<String, String>()
            try {
                for (id in snapshot) {
                    try {
                        deleteRecording(id)
                        removed.add(id)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: IllegalStateException) {
                        failures[id] = e.message ?: "Try again."
                    } catch (_: Exception) {
                        failures[id] = "Could not delete this recording. Try again."
                    }
                }
            } finally {
                mutableState.value = RecordingDeletionState(
                    result = RecordingDeletionResult(removed.toSet(), failures.toMap()),
                )
            }
        }
        return true
    }

    fun acknowledge(result: RecordingDeletionResult) {
        mutableState.update { if (it.result === result) it.copy(result = null) else it }
    }
}
