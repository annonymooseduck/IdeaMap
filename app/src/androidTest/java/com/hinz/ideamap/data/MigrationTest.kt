package com.hinz.ideamap.data

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MigrationTest {
    @Test fun versionOneRecordingSurvivesUpgradeWithFreshTranscriptionState() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "migration-${System.nanoTime()}.db"
        context.openOrCreateDatabase(name, 0, null).use { old ->
            old.execSQL("CREATE TABLE sessions (id TEXT NOT NULL PRIMARY KEY, createdAt INTEGER NOT NULL, audioPath TEXT NOT NULL, sampleRate INTEGER NOT NULL, durationMs INTEGER NOT NULL, status TEXT NOT NULL, errorMessage TEXT, channels INTEGER NOT NULL, bitsPerSample INTEGER NOT NULL)")
            old.execSQL("INSERT INTO sessions VALUES ('existing', 123, '/existing.wav', 16000, 1000, 'RECORDED', NULL, 1, 16)")
            old.version = 1
        }
        val database = Room.databaseBuilder(context, IdeaMapDatabase::class.java, name).addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11).build()
        try {
            val kept = database.sessions().get("existing")!!
            assertNull(kept.name)
            assertEquals(1,database.sessions().rename("existing","Garden plans"))
            assertEquals(kept.copy(name="Garden plans"),database.sessions().get("existing"))
            val synthetic = SyntheticTest("test", "garden-v1", "fictional test", "gemini-test", 1)
            database.syntheticTests().insert(synthetic)
            assertEquals(1, database.syntheticTests().claim("test"))
            assertEquals(0, database.syntheticTests().claim("test"))
            assertEquals(0, database.syntheticTests().delete("test"))
            database.syntheticTests().recover()
            assertEquals("INTERRUPTED", database.syntheticTests().get("test")!!.status)
            assertEquals("/existing.wav", kept.audioPath)
            assertEquals(RecordingStatus.RECORDED, kept.status)
            assertEquals(TranscriptionStatus.NOT_STARTED, kept.transcriptionStatus)
            assertNull(kept.rawTranscript); assertEquals(0L, kept.transcribedFrames)
            assertEquals(1, database.sessions().claimTranscription("existing", "base", 80))
            database.sessions().saveTranscript("existing", "Retained words", 8000, 400, 10000, 79)
            assertEquals(0, database.sessions().delete("existing"))
            database.sessions().recoverTranscriptions()
            assertEquals("Retained words", database.sessions().get("existing")!!.rawTranscript)
            assertEquals(TranscriptionStatus.INTERRUPTED, database.sessions().get("existing")!!.transcriptionStatus)
            database.cleanup().save(com.hinz.ideamap.cleanup.CleanupResult("existing", status="RUNNING", input="Retained words",cleanText="Retained words"))
            database.cleanup().recover()
            assertEquals("INTERRUPTED", database.cleanup().get("existing")!!.status)
            assertEquals("Retained words", database.sessions().get("existing")!!.rawTranscript)
            val draft=com.hinz.ideamap.redaction.RedactionDraft("existing","rev","Retained words","[PRIVATE_1]","{}")
            database.redactions().insert(draft)
            assertEquals(1,database.redactions().scanned("existing","rev","[PRIVATE_1]","{}"))
            assertEquals(1,database.redactions().claim("existing","rev",123,"gemini-test"))
            assertEquals(0,database.redactions().claim("existing","rev",124,"gemini-test"))
            database.redactions().recoverSends()
            assertEquals("INTERRUPTED",database.redactions().get("existing")!!.state)
            assertEquals(0,database.redactions().restart("existing","new","x","x","{}","local"))
            val library = RecordingFolders(database)
            assertTrue(library.folders.first().isEmpty())
            assertTrue(library.memberships.first().isEmpty())
            library.create(" Garden ")
            val folder = library.folders.first().single()
            assertEquals("Garden", folder.name)
            try {
                library.move(listOf("existing", "missing"), folder.id)
                fail("An invalid recording should roll back the move")
            } catch (_: IllegalStateException) {
                assertTrue(library.memberships.first().isEmpty())
            }
            library.move(listOf("existing"), folder.id)
            database.sessions().update(database.sessions().get("existing")!!.copy(name = "Garden plans revised"))
            assertEquals(RecordingFolderMembership("existing", folder.id), library.memberships.first().single())
            library.rename(folder.id, "Filed")
            assertEquals("Filed", library.folders.first().single().name)
            library.delete(folder.id)
            assertTrue(library.memberships.first().isEmpty())
            assertEquals("/existing.wav", database.sessions().get("existing")!!.audioPath)
            assertEquals("Retained words", database.sessions().get("existing")!!.rawTranscript)
            assertNotNull(database.redactions().get("existing"))
            library.create("Archive")
            library.move(listOf("existing"), library.folders.first().single().id)
            assertEquals(1, database.sessions().delete("existing"))
            assertTrue(library.memberships.first().isEmpty())
            assertEquals("Archive", library.folders.first().single().name)
            assertNull(database.redactions().get("existing"))
            assertNull(database.cleanup().get("existing"))
        } finally { database.close(); context.deleteDatabase(name) }
    }
}
