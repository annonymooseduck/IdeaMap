package com.hinz.ideamap.stt

import android.app.*
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.*
import androidx.core.app.NotificationCompat
import com.hinz.ideamap.IdeaMapApp
import com.hinz.ideamap.MainActivity
import com.hinz.ideamap.R
import com.hinz.ideamap.audio.CaptureBus
import com.hinz.ideamap.audio.CapturePhase
import com.hinz.ideamap.data.TranscriptionStatus
import kotlinx.coroutines.*
import java.io.File

class TranscriptionService : Service() {
    companion object {
        const val SESSION = "sessionId"
        const val LINKS_ONLY = "linksOnly"
        const val STOP = "com.hinz.ideamap.STOP_TRANSCRIPTION"
        private const val CHANNEL = "transcription"
        private const val NOTIFICATION = 2
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    @Volatile private var cancelled = false
    @Volatile private var interruption: String? = null
    @Volatile private var destroyed = false
    private var linksOnly = false
    private var finalized = false
    private var finalError: String? = null
    override fun onBind(intent: Intent?) = null
    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Local transcription", NotificationManager.IMPORTANCE_LOW))
    }
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) {
            cancelled = true
            if (job == null) stopSelf()
            else TranscriptionBus.state.value = TranscriptionBus.state.value.copy(phase = TranscriptionPhase.STOPPING)
            return START_NOT_STICKY
        }
        if (job != null) return START_NOT_STICKY
        val id = intent?.getStringExtra(SESSION)
        if (id == null || CaptureBus.state.value.phase != CapturePhase.IDLE) { stopSelf(); return START_NOT_STICKY }
        try {
            val type = if (Build.VERSION.SDK_INT >= 35) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING else ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            // ServiceCompat masks out mediaProcessing; minSdk 29 supports this native overload.
            startForeground(NOTIFICATION, notification(0, true), type)
            linksOnly = intent.getBooleanExtra(LINKS_ONLY, false)
            job = scope.launch { transcribe(id) }
        } catch (e: Exception) {
            finalError = e.message ?: "Cannot start local transcription."
            stopSelf()
        }
        return START_NOT_STICKY
    }
    private fun battery(): Int? = getSystemService(BatteryManager::class.java)
        .getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY).takeIf { it in 0..100 }
    private fun notification(progress: Int, preparing: Boolean = false): Notification {
        val open = PendingIntent.getActivity(this, 10, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val stop = PendingIntent.getService(this, 11, Intent(this, TranscriptionService::class.java).setAction(STOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return NotificationCompat.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_mic)
            .setContentTitle(if (linksOnly) "Building audio links locally" else "Transcribing on this phone")
            .setContentText(if (preparing) "Loading Whisper base…" else "$progress% complete")
            .setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true)
            .setProgress(100, progress, preparing).addAction(0, "Stop", stop).build()
    }
    private suspend fun refineLinks(engine: SpeechEngine, audio: File, rate: Int, id: String, lock: PowerManager.WakeLock) {
        val rows = AudioLinks.read(audio, rate, fine = true).toMutableList()
        if (AudioLinks.complete(audio, rows)) return
        if (rows.firstOrNull()?.start != 0L) rows.clear()
        var previousText = rows.map { it.text }.filter { it.isNotBlank() }.joinToString("\n\n")
        var previousFrame = rows.lastOrNull()?.end ?: 0L
        PcmChunkReader(audio, rate, sectionSeconds = 8).use { reader ->
            TranscriptionRunner().run(reader, engine, previousText, previousFrame, { cancelled }) { text, frames ->
                val sectionText = if (previousText.isBlank()) text else text.removePrefix(previousText).trim()
                rows.add(TimedSection(sectionText, previousFrame, frames))
                AudioLinks.save(audio, rate, rows, fine = true)
                previousText = text
                previousFrame = frames
                val progress = (frames * 100 / reader.totalFrames).toInt()
                TranscriptionBus.state.value = TranscriptionUiState(id,
                    if (cancelled) TranscriptionPhase.STOPPING else TranscriptionPhase.RUNNING, progress)
                if (!destroyed) getSystemService(NotificationManager::class.java).notify(NOTIFICATION, notification(progress))
                lock.acquire(10 * 60_000L)
            }
        }
    }

    private suspend fun transcribe(id: String) {
        val app = application as IdeaMapApp
        val lock = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "IdeaMap:Transcription").apply { setReferenceCounted(false) }
        var claimed = false
        var terminal = TranscriptionStatus.FAILED
        var failure: String? = null
        val started = SystemClock.elapsedRealtime()
        try {
            lock.acquire(10 * 60_000L)
            app.ready.await()
            if (cancelled) return
            val session = if (linksOnly) checkNotNull(app.repository.get(id)) else app.repository.beginTranscription(id, WhisperEngine.MODEL_ID, battery())
            check(session.status != com.hinz.ideamap.data.RecordingStatus.RECORDING)
            claimed = !linksOnly
            val audio = File(session.audioPath)
            val sections = AudioLinks.read(audio, session.sampleRate).filter { linksOnly || it.end <= session.transcribedFrames }.toMutableList()
            // Legacy/partial indexes without the beginning are rebuilt without touching saved text.
            if (linksOnly && sections.firstOrNull()?.start != 0L) sections.clear()
            val initialFrames = if (linksOnly) sections.lastOrNull()?.end ?: 0L else session.transcribedFrames
            val initialText = if (linksOnly) sections.map { it.text }.filter { it.isNotBlank() }.joinToString("\n\n") else session.rawTranscript.orEmpty()
            var previousText = initialText
            var previousFrame = initialFrames
            val memoryInfo = ActivityManager.MemoryInfo()
            getSystemService(ActivityManager::class.java).getMemoryInfo(memoryInfo)
            check(!memoryInfo.lowMemory && memoryInfo.availMem >= 768L * 1024 * 1024) { "Not enough free memory to load Whisper base. Close other apps and retry." }
            var peakMemory = maxOf(session.transcriptionMemoryKb, Debug.getPss())
            PcmChunkReader(File(session.audioPath), session.sampleRate).use { reader ->
                require(initialFrames <= reader.totalFrames) { "Saved progress does not match the recording." }
                WhisperEngine(app.models.verify(com.hinz.ideamap.models.ModelCatalog.speech)).use { engine ->
                    peakMemory = maxOf(peakMemory, Debug.getPss())
                    TranscriptionBus.state.value = TranscriptionUiState(id, if (cancelled) TranscriptionPhase.STOPPING else TranscriptionPhase.RUNNING, (initialFrames * 100 / reader.totalFrames).toInt())
                    val result = TranscriptionRunner().run(reader, engine, initialText, initialFrames,
                        cancelled = { cancelled }, checkpoint = { text, frames ->
                            peakMemory = maxOf(peakMemory, Debug.getPss())
                            val sectionText = if (previousText.isBlank()) text else text.removePrefix(previousText).trim()
                            sections.add(TimedSection(sectionText, previousFrame, frames))
                            AudioLinks.save(audio, session.sampleRate, sections)
                            if (!linksOnly) app.repository.saveTranscript(id, text, frames, session.transcriptionMs + SystemClock.elapsedRealtime() - started, peakMemory, battery())
                            previousText = text; previousFrame = frames
                            val progress = (frames * 100 / reader.totalFrames).toInt()
                            TranscriptionBus.state.value = TranscriptionUiState(id, if (cancelled) TranscriptionPhase.STOPPING else TranscriptionPhase.RUNNING, progress)
                            if (!destroyed) getSystemService(NotificationManager::class.java).notify(NOTIFICATION, notification(progress))
                            lock.acquire(10 * 60_000L)
                        })
                    terminal = if (result.cancelled) TranscriptionStatus.CANCELLED else TranscriptionStatus.DONE
                    if (result.cancelled) failure = "Stopped after the current section. Resume to continue from the saved point."
                    if (!result.cancelled) {
                        try { refineLinks(engine, audio, session.sampleRate, id, lock) }
                        catch (e: Exception) {
                            failure = "Transcript saved. Short audio indexing failed; use Improve audio links to retry."
                        }
                    }
                }
            }
            if (interruption != null) { terminal = TranscriptionStatus.INTERRUPTED; failure = interruption }
        } catch (e: Exception) {
            terminal = TranscriptionStatus.FAILED
            failure = e.message ?: "Local transcription failed. Your audio and saved text are kept."
        } catch (_: OutOfMemoryError) {
            terminal = TranscriptionStatus.FAILED
            failure = "Whisper ran out of memory. Your audio and saved text are kept. Close other apps before retrying."
        } catch (_: LinkageError) {
            terminal = TranscriptionStatus.FAILED
            failure = "This device could not load the local speech engine. Your recording is kept."
        } finally {
            try { if (claimed) app.repository.endTranscription(id, terminal, failure) }
            catch (_: Exception) { failure = "Could not finish saving transcription status. Reopen IdeaMap to recover saved progress." }
            if (lock.isHeld) lock.release()
            withContext(Dispatchers.Main) {
                finalized = true
                finalError = failure
                if (destroyed) TranscriptionBus.state.value = TranscriptionUiState(error = finalError)
                else { stopForeground(STOP_FOREGROUND_REMOVE); stopSelf() }
            }
        }
    }
    override fun onTimeout(startId: Int, fgsType: Int) {
        interruption = "Android stopped background transcription. Resume to continue from saved progress."
        cancelled = true
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }
    override fun onDestroy() {
        destroyed = true
        cancelled = true
        if (finalized || job == null) TranscriptionBus.state.value = TranscriptionUiState(error = finalError)
        else {
            if (interruption == null) interruption = "Transcription was interrupted. Resume to continue from the saved section."
            TranscriptionBus.state.value = TranscriptionBus.state.value.copy(phase = TranscriptionPhase.STOPPING)
        }
        super.onDestroy()
        // Native decode finishes the current section before releasing its model and stream.
    }
}
