package com.hinz.ideamap.data

import com.hinz.ideamap.audio.WavFile
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class SessionRepositoryTest {
    private class MemoryDao : SessionDao {
        val rows = linkedMapOf<String, Session>()
        private val changes = MutableStateFlow<List<Session>>(emptyList())
        override fun observeAll() = changes
        override suspend fun unfinished() = rows.values.filter { it.status == RecordingStatus.RECORDING }
        override suspend fun insert(session: Session) { check(!rows.containsKey(session.id)); rows[session.id] = session; changes.value = rows.values.toList() }
        override suspend fun update(session: Session) { check(rows.containsKey(session.id)); rows[session.id] = session; changes.value = rows.values.toList() }
        override suspend fun get(id: String) = rows[id]
        override suspend fun rename(id: String, name: String?): Int {
            val row = rows[id] ?: return 0
            if (row.status == RecordingStatus.RECORDING) return 0
            update(row.copy(name = name)); return 1
        }
        override suspend fun claimTranscription(id: String, model: String, battery: Int?): Int {
            val row = rows[id] ?: return 0
            if (row.status == RecordingStatus.RECORDING || row.durationMs <= 0 || row.transcriptionStatus in listOf(TranscriptionStatus.RUNNING, TranscriptionStatus.DONE)) return 0
            update(row.copy(transcriptionStatus = TranscriptionStatus.RUNNING, transcriptionError = null, transcriptionModel = model, transcriptionBatteryStart = row.transcriptionBatteryStart ?: battery))
            return 1
        }
        override suspend fun saveTranscript(id: String, text: String, frames: Long, elapsed: Long, memoryKb: Long, battery: Int?): Int {
            val row = rows[id] ?: return 0
            if (row.transcriptionStatus != TranscriptionStatus.RUNNING) return 0
            update(row.copy(rawTranscript = text, transcribedFrames = frames, transcriptionMs = elapsed, transcriptionMemoryKb = memoryKb, transcriptionBatteryEnd = battery))
            return 1
        }
        override suspend fun endTranscription(id: String, state: TranscriptionStatus, error: String?): Int {
            val row = rows[id] ?: return 0
            if (row.transcriptionStatus != TranscriptionStatus.RUNNING) return 0
            update(row.copy(transcriptionStatus = state, transcriptionError = error)); return 1
        }
        override suspend fun recoverTranscriptions(): Int {
            val unfinished = rows.values.filter { it.transcriptionStatus == TranscriptionStatus.RUNNING }
            unfinished.forEach { update(it.copy(transcriptionStatus = TranscriptionStatus.INTERRUPTED, transcriptionError = "Resume saved progress")) }
            return unfinished.size
        }

        override suspend fun delete(id: String): Int {
            val row = rows[id] ?: return 0
            if (row.status == RecordingStatus.RECORDING || row.transcriptionStatus == TranscriptionStatus.RUNNING) return 0
            rows.remove(id); changes.value = rows.values.toList(); return 1
        }
    }
    private fun withRepository(block: suspend (SessionRepository, MemoryDao) -> Unit) = runBlocking {
        val directory = kotlin.io.path.createTempDirectory("ideamap-repository").toFile()
        try { val dao = MemoryDao(); block(SessionRepository(dao, directory), dao) }
        finally { directory.deleteRecursively() }
    }
    @Test fun renamingKeepsAudioAndProcessingMetadata() = withRepository { repository, dao ->
        val session = repository.create(16000)
        WavFile.create(File(session.audioPath),16000); File(session.audioPath).appendBytes(ByteArray(32000))
        repository.finish(session)
        repository.beginTranscription(session.id,"base",80)
        repository.saveTranscript(session.id,"Keep these words",8000,20,30,79)
        val before = dao.get(session.id)!!
        repository.rename(session.id,"  Garden plans  ")
        assertEquals(before.copy(name="Garden plans"),dao.get(session.id))
        repository.rename(session.id," ")
        assertEquals(before,dao.get(session.id))
    }
    @Test fun identityIsSavedBeforeAudioFileExists() = withRepository { repository, dao ->
        val session = repository.create(16000)
        assertEquals(RecordingStatus.RECORDING, dao.get(session.id)!!.status)
        assertFalse(File(session.audioPath).exists())
        repository.recoverInterrupted()
        assertEquals(RecordingStatus.INTERRUPTED, dao.get(session.id)!!.status)
        assertNotNull(dao.get(session.id)!!.errorMessage)
    }
    @Test fun recoveryRetainsSamplesAndDoesNotChangeCompletedRecording() = withRepository { repository, dao ->
        val normal = repository.create(16000)
        WavFile.create(File(normal.audioPath), 16000)
        File(normal.audioPath).appendBytes(ByteArray(32000))
        val complete = repository.finish(normal)
        assertEquals(RecordingStatus.RECORDED, complete.status)
        assertEquals(1000L, complete.durationMs)
        val interrupted = repository.create(48000)
        WavFile.create(File(interrupted.audioPath), 48000)
        File(interrupted.audioPath).appendBytes(byteArrayOf(1,2,3,4,5))
        repository.recoverInterrupted()
        val recovered = dao.get(interrupted.id)!!
        assertEquals(RecordingStatus.INTERRUPTED, recovered.status)
        assertEquals(complete, dao.get(normal.id))
        assertArrayEquals(byteArrayOf(1,2,3,4), File(interrupted.audioPath).readBytes().drop(44).toByteArray())
        repository.recoverInterrupted()
        assertEquals(recovered, dao.get(interrupted.id))
    }
    @Test fun storageFailureRetainsPlayableAudioAndError() = withRepository { repository, _ ->
        val session = repository.create(16000)
        WavFile.create(File(session.audioPath), 16000)
        File(session.audioPath).appendBytes(ByteArray(64000))
        val result = repository.finish(session, "Storage full")
        assertEquals(RecordingStatus.INTERRUPTED, result.status)
        assertEquals(2000L, result.durationMs)
        assertEquals("Storage full", result.errorMessage)
        assertEquals(64044L, File(session.audioPath).length())
    }
    @Test fun zeroAudioCannotBecomeSuccessful() = withRepository { repository, _ ->
        val session = repository.create(16000)
        WavFile.create(File(session.audioPath), 16000)
        val result = repository.finish(session)
        assertEquals(RecordingStatus.INTERRUPTED, result.status)
        assertNotNull(result.errorMessage)
    }

    @Test fun deletionRemovesOnlySelectedCompletedRecording() = withRepository { repository, dao ->
        val first = repository.create(16000)
        WavFile.create(File(first.audioPath), 16000); File(first.audioPath).appendBytes(ByteArray(32000))
        repository.finish(first)
        val other = repository.create(16000)
        WavFile.create(File(other.audioPath), 16000); File(other.audioPath).appendBytes(ByteArray(32000))
        repository.finish(other)
        repository.delete(first.id)
        assertNull(dao.get(first.id)); assertFalse(File(first.audioPath).exists())
        assertNotNull(dao.get(other.id)); assertTrue(File(other.audioPath).exists())
        repository.delete(first.id) // Retrying an already completed deletion is safe.
    }
    @Test fun deletionRejectsActiveRecording() = withRepository { repository, dao ->
        val session = repository.create(16000)
        WavFile.create(File(session.audioPath), 16000)
        try { repository.delete(session.id); fail("Active capture must be kept") }
        catch (_: IllegalStateException) { }
        assertNotNull(dao.get(session.id)); assertTrue(File(session.audioPath).exists())
    }
    @Test fun interruptedSessionWithoutAudioCanBeDeleted() = withRepository { repository, dao ->
        val session = repository.create(16000)
        repository.recoverInterrupted()
        repository.delete(session.id)
        assertNull(dao.get(session.id))
    }
    @Test fun failedFileRemovalKeepsSessionAndUnrelatedFiles() = withRepository { repository, dao ->
        val session = repository.create(16000)
        repository.recoverInterrupted()
        val unexpectedDirectory = File(session.audioPath).apply { mkdir() }
        val child = File(unexpectedDirectory, "keep.txt").apply { writeText("keep") }
        try { repository.delete(session.id); fail("Directories must not be removed") }
        catch (_: IllegalStateException) { }
        assertNotNull(dao.get(session.id)); assertTrue(child.isFile)
    }

    @Test fun interruptedTranscriptionResumesWithoutClearingTextOrAudio() = withRepository { repository, dao ->
        val session = repository.create(16000)
        WavFile.create(File(session.audioPath), 16000); File(session.audioPath).appendBytes(ByteArray(64000))
        repository.finish(session)
        repository.beginTranscription(session.id, "base", 80)
        repository.saveTranscript(session.id, "Saved words", 16000, 500, 100000, 79)
        repository.recoverInterrupted()
        val recovered = dao.get(session.id)!!
        assertEquals(TranscriptionStatus.INTERRUPTED, recovered.transcriptionStatus)
        assertEquals("Saved words", recovered.rawTranscript)
        assertEquals(16000L, recovered.transcribedFrames)
        assertEquals(64044L, File(session.audioPath).length())
        val resumed = repository.beginTranscription(session.id, "base", 75)
        assertEquals("Saved words", resumed.rawTranscript)
        assertEquals(80, resumed.transcriptionBatteryStart)
        repository.saveTranscript(session.id, "Saved words and more", 32000, 900, 110000, 74)
        repository.endTranscription(session.id, TranscriptionStatus.DONE, null)
        repository.recoverInterrupted()
        assertEquals(TranscriptionStatus.DONE, dao.get(session.id)!!.transcriptionStatus)
    }
    @Test fun transcriptionPreventsDeletionUntilStopped() = withRepository { repository, dao ->
        val session = repository.create(16000)
        WavFile.create(File(session.audioPath), 16000); File(session.audioPath).appendBytes(ByteArray(32000))
        repository.finish(session); repository.beginTranscription(session.id, "base", null)
        try { repository.delete(session.id); fail("Running transcription must retain audio") }
        catch (_: IllegalStateException) { }
        assertTrue(File(session.audioPath).isFile)
        repository.endTranscription(session.id, TranscriptionStatus.CANCELLED, "Stopped")
        repository.delete(session.id)
        assertNull(dao.get(session.id)); assertFalse(File(session.audioPath).exists())
    }
    @Test fun activeRecordingCannotBeClaimedForTranscription() = withRepository { repository, dao ->
        val session = repository.create(16000)
        try { repository.beginTranscription(session.id, "base", null); fail("Capture is still active") }
        catch (_: IllegalStateException) { }
        assertEquals(TranscriptionStatus.NOT_STARTED, dao.get(session.id)!!.transcriptionStatus)
    }
    @Test fun modelMismatchDoesNotOverwritePartialTranscript() = withRepository { repository, dao ->
        val session = repository.create(16000)
        WavFile.create(File(session.audioPath), 16000); File(session.audioPath).appendBytes(ByteArray(32000))
        repository.finish(session); repository.beginTranscription(session.id, "base", null)
        repository.saveTranscript(session.id, "Keep this", 8000, 20, 30, null)
        repository.endTranscription(session.id, TranscriptionStatus.FAILED, "Retry")
        try { repository.beginTranscription(session.id, "another model", null); fail("Mismatched checkpoint") }
        catch (_: IllegalStateException) { }
        assertEquals("Keep this", dao.get(session.id)!!.rawTranscript)
        assertEquals(8000L, dao.get(session.id)!!.transcribedFrames)
    }
}
