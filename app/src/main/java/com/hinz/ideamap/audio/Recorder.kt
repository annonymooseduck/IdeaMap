package com.hinz.ideamap.audio

import com.hinz.ideamap.stt.TranscriptionBus
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.getAndUpdate

enum class CapturePhase { IDLE, STARTING, RECORDING, STOPPING }
data class CaptureState(
    val phase: CapturePhase = CapturePhase.IDLE,
    val elapsedMs: Long = 0,
    val error: String? = null,
    val savedSessionId: String? = null,
)
interface Recorder {
    val state: StateFlow<CaptureState>
    fun start()
    fun stop()
}
/** Process state is intentionally ephemeral: a dead process must never resume capture. */
object CaptureBus {
    val state = MutableStateFlow(CaptureState())

    fun acknowledgeSavedSession(id: String): Boolean =
        state.getAndUpdate { if (it.savedSessionId == id) it.copy(savedSessionId = null) else it }.savedSessionId == id
}
class ServiceRecorder(private val context: Context) : Recorder {
    override val state: StateFlow<CaptureState> = CaptureBus.state
    override fun start() {
        if (TranscriptionBus.state.value.busy || com.hinz.ideamap.cleanup.CleanupBus.state.value.busy) return
        if (!CaptureBus.state.compareAndSet(state.value.takeIf { it.phase == CapturePhase.IDLE && it.savedSessionId == null } ?: return,
                CaptureState(CapturePhase.STARTING))) return
        try { ContextCompat.startForegroundService(context, Intent(context, RecordingService::class.java)) }
        catch (e: Exception) { CaptureBus.state.value = CaptureState(error = e.message ?: "Cannot start recording.") }
    }
    override fun stop() {
        try { context.startService(Intent(context, RecordingService::class.java).setAction(RecordingService.STOP)) }
        catch (e: Exception) { CaptureBus.state.value = state.value.copy(error = e.message ?: "Cannot stop recording.") }
    }
}
