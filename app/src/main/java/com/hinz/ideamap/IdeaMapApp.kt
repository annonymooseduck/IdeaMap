package com.hinz.ideamap

import android.app.Application
import androidx.room.Room
import com.hinz.ideamap.data.*
import com.hinz.ideamap.gemini.*
import kotlinx.coroutines.*
import java.io.File

class IdeaMapApp : Application() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    lateinit var repository: SessionRepository; private set
    lateinit var ready: Deferred<Unit>; private set
    lateinit var geminiSettings: GeminiSettings; private set
    lateinit var syntheticRepository: SyntheticRepository; private set
    lateinit var geminiController: GeminiController; private set
    override fun onCreate() {
        super.onCreate()
        val database = Room.databaseBuilder(this, IdeaMapDatabase::class.java, "ideamap.db").addMigrations(MIGRATION_1_2, MIGRATION_2_3).build()
        repository = SessionRepository(database.sessions(), File(filesDir, "recordings"))
        geminiSettings = GeminiSettings(this)
        syntheticRepository = SyntheticRepository(database.syntheticTests(), geminiSettings, GeminiClient())
        ready = scope.async { repository.recoverInterrupted(); syntheticRepository.recover() }
        geminiController = GeminiController(syntheticRepository, scope, ready)
    }
}
