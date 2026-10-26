package com.hinz.ideamap.gemini

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow

data class GeminiUiState(val busy: Boolean = false, val message: String? = null)
class GeminiController(private val repository: SyntheticRepository, private val scope: CoroutineScope, private val ready: Deferred<Unit>) {
    val state = MutableStateFlow(GeminiUiState())
    @Synchronized fun send(id: String) {
        if (state.value.busy) return
        state.value = GeminiUiState(busy = true)
        scope.launch {
            var message: String? = null
            try { ready.await(); repository.send(id) }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { message = when(e) { is GeminiFailure, is IllegalStateException -> e.message; else -> "Could not start this test. Check settings and try again." } }
            finally { state.value = GeminiUiState(message = message) }
        }
    }
}
