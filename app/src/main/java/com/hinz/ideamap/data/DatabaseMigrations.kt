package com.hinz.ideamap.data

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE sessions ADD COLUMN rawTranscript TEXT")
        db.execSQL("ALTER TABLE sessions ADD COLUMN transcriptionStatus TEXT NOT NULL DEFAULT 'NOT_STARTED'")
        db.execSQL("ALTER TABLE sessions ADD COLUMN transcribedFrames INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE sessions ADD COLUMN transcriptionError TEXT")
        db.execSQL("ALTER TABLE sessions ADD COLUMN transcriptionModel TEXT")
        db.execSQL("ALTER TABLE sessions ADD COLUMN transcriptionMs INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE sessions ADD COLUMN transcriptionMemoryKb INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE sessions ADD COLUMN transcriptionBatteryStart INTEGER")
        db.execSQL("ALTER TABLE sessions ADD COLUMN transcriptionBatteryEnd INTEGER")
    }
}

val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS synthetic_tests (id TEXT NOT NULL, fixtureId TEXT NOT NULL, inputText TEXT NOT NULL, model TEXT NOT NULL, createdAt INTEGER NOT NULL, status TEXT NOT NULL, resultJson TEXT, warnings TEXT, error TEXT, PRIMARY KEY(id))")
    }
}

val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS cleanup (sessionId TEXT NOT NULL, status TEXT NOT NULL, model TEXT NOT NULL, input TEXT NOT NULL, cleanText TEXT NOT NULL, completedChunks INTEGER NOT NULL, totalChunks INTEGER NOT NULL, elapsedMs INTEGER NOT NULL, memoryKb INTEGER NOT NULL, batteryStart INTEGER, batteryEnd INTEGER, error TEXT, PRIMARY KEY(sessionId), FOREIGN KEY(sessionId) REFERENCES sessions(id) ON UPDATE NO ACTION ON DELETE CASCADE)")
    }
}

val MIGRATION_4_5 = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE cleanup ADD COLUMN reviewNotes TEXT")
        db.execSQL("ALTER TABLE cleanup ADD COLUMN rejectedPreview TEXT")
    }
}

val MIGRATION_5_6 = object : Migration(5, 6) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE cleanup ADD COLUMN backend TEXT NOT NULL DEFAULT 'CPU'")
        db.execSQL("ALTER TABLE cleanup ADD COLUMN backendNote TEXT")
    }
}

val MIGRATION_6_7 = object : Migration(6, 7) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE cleanup ADD COLUMN sectionMode TEXT NOT NULL DEFAULT 'Standard'")
    }
}

val MIGRATION_7_8 = object : Migration(7, 8) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS redactions (sessionId TEXT NOT NULL, revision TEXT NOT NULL, source TEXT NOT NULL, preview TEXT NOT NULL, mappingJson TEXT NOT NULL, state TEXT NOT NULL, scanModel TEXT NOT NULL, model TEXT NOT NULL, attemptedAt INTEGER, resultJson TEXT, warnings TEXT, error TEXT, PRIMARY KEY(sessionId), FOREIGN KEY(sessionId) REFERENCES sessions(id) ON UPDATE NO ACTION ON DELETE CASCADE)")
    }
}

val MIGRATION_8_9 = object : Migration(8, 9) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE sessions ADD COLUMN name TEXT")
    }
}

val MIGRATION_9_10 = object : Migration(9, 10) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("""
            CREATE TABLE IF NOT EXISTS map_merges (
                id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, sessionId TEXT NOT NULL,
                baseRevision TEXT NOT NULL, sourceId TEXT NOT NULL, mapJson TEXT NOT NULL,
                evidenceJson TEXT NOT NULL, resolutionsJson TEXT NOT NULL, privatePhrasesJson TEXT NOT NULL,
                FOREIGN KEY(sessionId) REFERENCES redactions(sessionId) ON UPDATE NO ACTION ON DELETE CASCADE
            )
        """.trimIndent())
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_map_merges_sessionId_baseRevision_sourceId ON map_merges (sessionId, baseRevision, sourceId)")
    }
}

val MIGRATION_10_11 = object : Migration(10, 11) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS recording_folders (id TEXT NOT NULL, name TEXT NOT NULL, nameKey TEXT NOT NULL, PRIMARY KEY(id))")
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_recording_folders_nameKey ON recording_folders (nameKey)")
        db.execSQL("""
            CREATE TABLE IF NOT EXISTS recording_folder_memberships (
                sessionId TEXT NOT NULL, folderId TEXT NOT NULL, PRIMARY KEY(sessionId),
                FOREIGN KEY(sessionId) REFERENCES sessions(id) ON UPDATE NO ACTION ON DELETE CASCADE,
                FOREIGN KEY(folderId) REFERENCES recording_folders(id) ON UPDATE NO ACTION ON DELETE CASCADE
            )
        """.trimIndent())
        db.execSQL("CREATE INDEX IF NOT EXISTS index_recording_folder_memberships_folderId ON recording_folder_memberships (folderId)")
    }
}
