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
