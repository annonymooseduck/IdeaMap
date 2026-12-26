package com.hinz.ideamap.audio

import android.Manifest
import android.app.*
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.*
import android.os.*
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.hinz.ideamap.*
import com.hinz.ideamap.data.RecordingStatus
import com.hinz.ideamap.data.Session
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.update
import java.io.File
import java.io.RandomAccessFile

class RecordingService : Service() {
    companion object { const val STOP = "com.hinz.ideamap.STOP"; private const val CHANNEL = "recording" }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var stopping = false
    @Volatile private var userStopped = false
    @Volatile private var interruption: String? = null
    private var job: Job? = null
    private var destroyed = false
    private var finalized = false
    private var finalError: String? = null
    private var savedSessionId: String? = null
    override fun onBind(intent: Intent?) = null
    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Recording", NotificationManager.IMPORTANCE_LOW))
    }
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) {
            if (job == null) {
                stopSelf()
            } else {
                userStopped = true
                stopping = true
                CaptureBus.state.value = CaptureBus.state.value.copy(phase = CapturePhase.STOPPING)
            }
            return START_NOT_STICKY
        }
        if (job != null) return START_NOT_STICKY
        try {
            val type = if (Build.VERSION.SDK_INT >= 30) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0
            ServiceCompat.startForeground(this, 1, notification(), type)
            job = scope.launch { capture() }
        } catch (e: Exception) {
            CaptureBus.state.value = CaptureState(error = e.message ?: "Microphone service could not start.")
            stopSelf()
        }
        return START_NOT_STICKY
    }
    private fun notification(): Notification {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val stop = PendingIntent.getService(this, 1, Intent(this, RecordingService::class.java).setAction(STOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return NotificationCompat.Builder(this, CHANNEL).setSmallIcon(com.hinz.ideamap.R.drawable.ic_mic)
            .setContentTitle("IdeaMap is recording").setContentText("Your audio is being saved on this phone.")
            .setContentIntent(open).setOngoing(true).setUsesChronometer(true).setWhen(System.currentTimeMillis())
            .addAction(0, "Stop recording", stop).build()
    }
    @Suppress("MissingPermission")
    private fun openAudio(): Pair<AudioRecord, Int> {
        check(ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) { "Microphone permission is required." }
        for (rate in listOf(16000, 48000, 44100)) {
            val minimum = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            if (minimum <= 0) continue
            val candidate = try { AudioRecord(MediaRecorder.AudioSource.MIC, rate, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT, maxOf(minimum * 2, rate / 5 * 2)) } catch (_: IllegalArgumentException) { continue }
            if (candidate.state == AudioRecord.STATE_INITIALIZED) return candidate to rate
            candidate.release()
        }
        error("No supported microphone format was found.")
    }
    private suspend fun capture() {
        val app = application as IdeaMapApp
        var audio: AudioRecord? = null
        var session: Session? = null
        var failure: String? = null
        var completedSession: Session? = null
        val lock = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "IdeaMap:Recording").apply { setReferenceCounted(false) }
        try {
            lock.acquire(60_000L)
            app.ready.await()
            if (stopping) return
            val (input, rate) = openAudio(); audio = input
            session = app.repository.create(rate)
            val file = File(session.audioPath)
            WavFile.create(file, rate)
            RandomAccessFile(file, "rw").use { output ->
                output.seek(WavFile.HEADER_BYTES)
                val buffer = ByteArray(rate / 10 * 2)
                var bytes = 0L
                var synced = 0L
                input.startRecording()
                check(input.recordingState == AudioRecord.RECORDSTATE_RECORDING) { "Microphone is unavailable." }
                CaptureBus.state.value = CaptureState(CapturePhase.RECORDING)
                while (!stopping) {
                    val count = input.read(buffer, 0, buffer.size, AudioRecord.READ_BLOCKING)
                    check(count > 0) { "Microphone stopped delivering audio (code $count)." }
                    check(input.activeRecordingConfiguration?.isClientSilenced != true) { "Android silenced the microphone, possibly because another app is using it." }
                    check(bytes + count <= WavFile.MAX_DATA_BYTES) { "Maximum WAV recording size reached." }
                    output.write(buffer, 0, count); bytes += count
                    CaptureBus.state.value = CaptureState(if (stopping) CapturePhase.STOPPING else CapturePhase.RECORDING, WavFile.durationMs(bytes, rate))
                    if (bytes - synced >= rate * 2) {
                        output.fd.sync(); synced = bytes
                        // Renew a bounded lock only while capture is making progress.
                        lock.acquire(60_000L)
                        check(file.parentFile!!.usableSpace > 1024 * 1024) { "Storage is nearly full. Captured audio has been kept." }
                    }
                }
                output.fd.sync()
            }
            failure = interruption
        } catch (e: Exception) {
            failure = e.message ?: "Recording was interrupted."
        } finally {
            CaptureBus.state.value = CaptureBus.state.value.copy(phase = CapturePhase.STOPPING)
            try { audio?.stop() } catch (_: Exception) { }
            audio?.release()
            try {
                completedSession = session?.let { app.repository.finish(it, failure) }
                failure = completedSession?.errorMessage ?: failure
            } catch (e: Exception) {
                failure = "Audio remains on this phone, but saving session details failed: ${e.message}. Reopen IdeaMap to recover it."
            }
            if (lock.isHeld) lock.release()
            withContext(Dispatchers.Main) {
                finalized = true
                finalError = failure
                savedSessionId = completedSession?.takeIf { userStopped && it.status == RecordingStatus.RECORDED }?.id
                // Enable a new recording only after Android has destroyed this service.
                if (destroyed) publishIdle()
                else { stopForeground(STOP_FOREGROUND_REMOVE); stopSelf() }
            }
        }
    }
    private fun publishIdle() {
        CaptureBus.state.update {
            CaptureState(error = finalError ?: it.error, savedSessionId = savedSessionId ?: it.savedSessionId)
        }
    }
    override fun onDestroy() {
        destroyed = true
        if (!finalized && job != null) {
            interruption = "Recording service was interrupted. Captured audio has been kept."
            stopping = true
            CaptureBus.state.value = CaptureBus.state.value.copy(phase = CapturePhase.STOPPING)
        } else {
            publishIdle()
        }
        super.onDestroy()
        // Let the short blocking read return and finalize the file; process death is recovered at startup.
    }
}
