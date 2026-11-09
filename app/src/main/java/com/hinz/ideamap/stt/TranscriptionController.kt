package com.hinz.ideamap.stt

import android.content.Context
import android.content.Intent
import androidx.annotation.MainThread
import androidx.core.content.ContextCompat
import com.hinz.ideamap.audio.CaptureBus
import com.hinz.ideamap.audio.CapturePhase
import kotlinx.coroutines.flow.MutableStateFlow

enum class TranscriptionPhase { IDLE, STARTING, RUNNING, STOPPING }
data class TranscriptionUiState(
    val sessionId: String? = null,
    val phase: TranscriptionPhase = TranscriptionPhase.IDLE,
    val progress: Int = 0,
    val error: String? = null,
) { val busy get() = phase != TranscriptionPhase.IDLE }
object TranscriptionBus { val state = MutableStateFlow(TranscriptionUiState()) }

class TranscriptionController(private val context: Context) {
    @MainThread
    fun start(id: String, linksOnly: Boolean = false) {
        if (com.hinz.ideamap.cleanup.CleanupBus.state.value.busy || com.hinz.ideamap.models.DownloadBus.state.value.busy) return
        if (CaptureBus.state.value.phase != CapturePhase.IDLE || TranscriptionBus.state.value.busy) return
        if (!(context.applicationContext as com.hinz.ideamap.IdeaMapApp).models.ready(com.hinz.ideamap.models.ModelCatalog.speech)) { TranscriptionBus.state.value = TranscriptionUiState(error = "Download Whisper base in Local models first."); return }
        TranscriptionBus.state.value = TranscriptionUiState(id, TranscriptionPhase.STARTING)
        try { ContextCompat.startForegroundService(context, Intent(context, TranscriptionService::class.java).putExtra(TranscriptionService.SESSION, id).putExtra(TranscriptionService.LINKS_ONLY, linksOnly)) }
        catch (e: Exception) { TranscriptionBus.state.value = TranscriptionUiState(error = e.message ?: "Cannot start local transcription.") }
    }
    @MainThread
    fun stop() {
        if (!TranscriptionBus.state.value.busy) return
        try { context.startService(Intent(context, TranscriptionService::class.java).setAction(TranscriptionService.STOP)) }
        catch (e: Exception) { TranscriptionBus.state.value = TranscriptionBus.state.value.copy(error = e.message ?: "Cannot stop transcription.") }
    }
}
