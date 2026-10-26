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
