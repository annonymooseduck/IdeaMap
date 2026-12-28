package com.hinz.ideamap.data

import com.hinz.ideamap.audio.WavFile
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

class SessionRepository(private val dao: SessionDao, private val audioDirectory: File) {
    val sessions = dao.observeAll()
    suspend fun get(id: String) = dao.get(id)
    suspend fun rename(id: String, name: String) = withContext(NonCancellable + Dispatchers.IO) {
        val clean = name.trim().replace(Regex("\\s+"), " ")
        require(clean.length <= 120 && clean.none { it.isISOControl() }) { "Use a name of up to 120 characters." }
        check(dao.rename(id, clean.ifBlank { null }) == 1) { "Stop recording before renaming, or reopen the recording." }
    }
    suspend fun beginTranscription(id: String, model: String, battery: Int?): Session {
        val session = checkNotNull(dao.get(id)) { "This recording no longer exists." }
        check(session.transcriptionModel == null || session.transcriptionModel == model) { "This partial transcript uses a different model." }
        check(dao.claimTranscription(id, model, battery) == 1) { "This recording cannot be transcribed right now." }
        return checkNotNull(dao.get(id))
    }
    suspend fun saveTranscript(id: String, text: String, frames: Long, elapsed: Long, memoryKb: Long, battery: Int?) {
        check(dao.saveTranscript(id, text, frames, elapsed, memoryKb, battery) == 1) { "Could not save transcript progress." }
    }
    suspend fun endTranscription(id: String, state: TranscriptionStatus, error: String?) {
        require(state in listOf(TranscriptionStatus.DONE, TranscriptionStatus.CANCELLED, TranscriptionStatus.INTERRUPTED, TranscriptionStatus.FAILED))
        dao.endTranscription(id, state, error)
    }
    suspend fun create(sampleRate: Int): Session {
        check(audioDirectory.isDirectory || audioDirectory.mkdirs()) { "Cannot create audio directory." }
        check(audioDirectory.usableSpace > 2 * 1024 * 1024) { "Storage is full. Free space before recording." }
        val id = UUID.randomUUID().toString()
        val session = Session(id, System.currentTimeMillis(), File(audioDirectory, "$id.wav").absolutePath, sampleRate)
        dao.insert(session) // Persist identity before touching the microphone.
        return session
    }
    suspend fun finish(session: Session, error: String? = null): Session {
        var failure = error
        val bytes = try { WavFile.repair(File(session.audioPath), session.sampleRate) }
        catch (e: Exception) { failure = listOfNotNull(failure, e.message ?: "Audio could not be finalized.").joinToString(" "); 0L }
        if (bytes == 0L && failure == null) failure = "No audio was captured. Try recording again."
        return session.copy(durationMs = WavFile.durationMs(bytes, session.sampleRate),
            status = RecordingRules.completed(bytes, failure), errorMessage = failure).also { dao.update(it) }
    }
    /** Finish an approved deletion even if the screen rotates or leaves composition. */
    suspend fun delete(id: String) = withContext(NonCancellable + Dispatchers.IO) {
        check(com.hinz.ideamap.cleanup.CleanupBus.state.value.id != id) { "Stop cleanup before deleting this recording." }
        check(com.hinz.ideamap.stt.TranscriptionBus.state.value.sessionId != id) { "Stop audio processing before deleting this recording." }
        val session = dao.get(id) ?: return@withContext
        check(session.status != RecordingStatus.RECORDING) { "Stop the recording before deleting it." }
        check(session.transcriptionStatus != TranscriptionStatus.RUNNING) { "Stop transcription before deleting this recording." }
        val file = File(session.audioPath).canonicalFile
        check(file.parentFile == audioDirectory.canonicalFile && file.name == "${session.id}.wav") {
            "The recording has an unexpected file location. Nothing was deleted."
        }
        // Keep the recording when a derived index cannot be removed.
        check(!file.exists() || file.isFile) { "The recording audio is unavailable for deletion." }
        val index = com.hinz.ideamap.stt.AudioLinks.file(file)
        check(!index.exists() || index.delete()) { "Could not delete audio links. Try again." }
        File(index.path + ".tmp").delete()
        val fineIndex = com.hinz.ideamap.stt.AudioLinks.file(file, fine = true)
        check(!fineIndex.exists() || fineIndex.delete()) { "Could not delete short audio links. Try again." }
        File(fineIndex.path + ".tmp").delete()
        check(!file.exists() || file.delete()) {
            "Could not delete the audio file. The recording is still listed."
        }
        check(dao.delete(id) == 1) { "The recording changed before deletion could finish." }
        Unit
    }
    suspend fun recoverInterrupted() {
        dao.unfinished().forEach { finish(it, "Recording was interrupted. Any recoverable audio has been kept.") }
        dao.recoverTranscriptions()
    }
}
