package com.hinz.ideamap.data

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.hinz.ideamap.audio.WavFile
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class RecoveryTest {
    @Test fun startupRecoveryPreservesAudioAndDoesNotTouchCompletedSessions() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, IdeaMapDatabase::class.java).build()
        val directory = File(context.cacheDir, "recovery-${System.nanoTime()}").apply { mkdirs() }
        try {
            val repository = SessionRepository(db.sessions(), directory)
            val done = repository.create(16000)
            WavFile.create(File(done.audioPath), 16000); File(done.audioPath).appendBytes(ByteArray(32000))
            repository.finish(done)
            val interrupted = repository.create(16000)
            WavFile.create(File(interrupted.audioPath), 16000); File(interrupted.audioPath).appendBytes(byteArrayOf(1,2,3,4,5))
            val missing = repository.create(16000)
            repository.recoverInterrupted(); repository.recoverInterrupted()
            assertEquals(RecordingStatus.RECORDED, db.sessions().get(done.id)!!.status)
            assertEquals(RecordingStatus.INTERRUPTED, db.sessions().get(interrupted.id)!!.status)
            assertEquals(48L, File(interrupted.audioPath).length())
            assertEquals(RecordingStatus.INTERRUPTED, db.sessions().get(missing.id)!!.status)
            assertNotNull(db.sessions().get(missing.id)!!.errorMessage)
            assertTrue(db.sessions().unfinished().isEmpty())
        } finally { db.close(); directory.deleteRecursively() }
    }
}
