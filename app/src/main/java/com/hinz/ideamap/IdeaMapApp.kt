package com.hinz.ideamap

import android.app.Application
import androidx.room.Room
import androidx.room.withTransaction
import com.hinz.ideamap.data.*
import com.hinz.ideamap.gemini.*
import kotlinx.coroutines.*
import java.io.File

class IdeaMapApp : Application() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    lateinit var repository: SessionRepository; private set
    lateinit var folders: RecordingFolders; private set
    internal lateinit var recordingDeletion: RecordingDeletion; private set
    lateinit var ready: Deferred<Unit>; private set
    lateinit var geminiSettings: GeminiSettings; private set
    lateinit var syntheticRepository: SyntheticRepository; private set
    lateinit var geminiController: GeminiController; private set
    lateinit var cleanup: com.hinz.ideamap.cleanup.CleanupDao; private set
    lateinit var models: com.hinz.ideamap.models.ModelStore; private set
    lateinit var redactions: com.hinz.ideamap.redaction.RedactionRepository; private set
    internal lateinit var merges: com.hinz.ideamap.merge.MapMergeRepository; private set
    val redactionActions by lazy { com.hinz.ideamap.redaction.RedactionActions(scope) }
    val reviewedDrafts by lazy {
        com.hinz.ideamap.cleanup.ReviewedDraftSaver(scope,
            readRaw = { repository.get(it)?.rawTranscript }, write = { redactions.dao.invalidate(it.sessionId); cleanup.save(it) },
            claim = { id ->
                val current = com.hinz.ideamap.cleanup.CleanupBus.state.value
                !current.busy && com.hinz.ideamap.cleanup.CleanupBus.state.compareAndSet(current,
                    com.hinz.ideamap.cleanup.CleanupState(id, "Saving reviewed draft…"))
            }, release = { com.hinz.ideamap.cleanup.CleanupBus.state.value = com.hinz.ideamap.cleanup.CleanupState() })
    }
    fun clearMapViews(id:String,synthetic:Boolean=false) {
        val prefs=getSharedPreferences("map-views",0)
        val prefix=(if(synthetic)"test:" else "session:")+id+":"
        val editor=prefs.edit()
        prefs.all.keys.filter{it.startsWith(prefix)}.forEach{editor.remove(it)}
        editor.apply()
    }
    override fun onCreate() {
        super.onCreate()
        models = com.hinz.ideamap.models.ModelStore(File(noBackupFilesDir,"models"), cacheDir) {
            com.hinz.ideamap.redaction.GgufPrivacy.hasAccess(this)
        }
        val database = Room.databaseBuilder(this, IdeaMapDatabase::class.java, "ideamap.db").addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11).build()
        folders = RecordingFolders(database)
        cleanup = database.cleanup()
        repository = SessionRepository(database.sessions(), File(filesDir, "recordings"))
        geminiSettings = GeminiSettings(this)
        syntheticRepository = SyntheticRepository(database.syntheticTests(), geminiSettings, GeminiClient())
        redactions = com.hinz.ideamap.redaction.RedactionRepository(database.redactions(),
            source = { id -> com.hinz.ideamap.redaction.SelectedTranscript.text(repository.get(id)?.rawTranscript, cleanup.get(id)) },
            settings = geminiSettings, gateway = GeminiClient())
        merges = com.hinz.ideamap.merge.MapMergeRepository(this, database)
        recordingDeletion = RecordingDeletion(scope) { id ->
            database.withTransaction {
                when (redactions.dao.get(id)?.state) {
                    "QUEUED", "SENDING" -> error("Cancel the queued map or wait for the request to finish.")
                    "SCANNING" -> error("Wait for the privacy scan to finish.")
                }
                repository.delete(id)
            }
            clearMapViews(id)
        }
        ready = scope.async { repository.recoverInterrupted(); syntheticRepository.recover(); cleanup.recover(); database.redactions().recoverSends(); database.redactions().recoverScans(); com.hinz.ideamap.queue.MapQueue(this@IdeaMapApp).recover(); Unit }
        geminiController = GeminiController(syntheticRepository, scope, ready)
    }
}
