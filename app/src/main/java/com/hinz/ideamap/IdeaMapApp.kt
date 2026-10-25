package com.hinz.ideamap

import android.app.Application
import androidx.room.Room
import com.hinz.ideamap.data.*
import kotlinx.coroutines.*
import java.io.File

class IdeaMapApp : Application() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    lateinit var repository: SessionRepository; private set
    lateinit var ready: Deferred<Unit>; private set
    override fun onCreate() {
        super.onCreate()
        val database = Room.databaseBuilder(this, IdeaMapDatabase::class.java, "ideamap.db").addMigrations(MIGRATION_1_2).build()
        repository = SessionRepository(database.sessions(), File(filesDir, "recordings"))
        ready = scope.async { repository.recoverInterrupted() }
    }
}
