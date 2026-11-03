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
    lateinit var cleanup: com.hinz.ideamap.cleanup.CleanupDao; private set
    lateinit var models: com.hinz.ideamap.models.ModelStore; private set
    val reviewedDrafts by lazy {
        com.hinz.ideamap.cleanup.ReviewedDraftSaver(scope,
            readRaw = { repository.get(it)?.rawTranscript }, write = { cleanup.save(it) },
            claim = { id ->
                val current = com.hinz.ideamap.cleanup.CleanupBus.state.value
                !current.busy && com.hinz.ideamap.cleanup.CleanupBus.state.compareAndSet(current,
                    com.hinz.ideamap.cleanup.CleanupState(id, "Saving reviewed draft…"))
            }, release = { com.hinz.ideamap.cleanup.CleanupBus.state.value = com.hinz.ideamap.cleanup.CleanupState() })
    }
    override fun onCreate() {
        super.onCreate()
        models = com.hinz.ideamap.models.ModelStore(File(noBackupFilesDir,"models"))
        val database = Room.databaseBuilder(this, IdeaMapDatabase::class.java, "ideamap.db").addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7).build()
        cleanup = database.cleanup()
        repository = SessionRepository(database.sessions(), File(filesDir, "recordings"))
        geminiSettings = GeminiSettings(this)
        syntheticRepository = SyntheticRepository(database.syntheticTests(), geminiSettings, GeminiClient())
        ready = scope.async { repository.recoverInterrupted(); syntheticRepository.recover(); cleanup.recover() }
        geminiController = GeminiController(syntheticRepository, scope, ready)
    }
}
