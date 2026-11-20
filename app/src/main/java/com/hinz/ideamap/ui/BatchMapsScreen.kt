package com.hinz.ideamap.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hinz.ideamap.IdeaMapApp
import com.hinz.ideamap.audio.CaptureBus
import com.hinz.ideamap.audio.CapturePhase
import com.hinz.ideamap.batch.*
import com.hinz.ideamap.cleanup.CleanupBus
import com.hinz.ideamap.cleanup.CleanupController
import com.hinz.ideamap.data.RecordingStatus
import com.hinz.ideamap.data.Session
import com.hinz.ideamap.merge.displayName
import com.hinz.ideamap.models.DownloadBus
import com.hinz.ideamap.models.ModelCatalog
import com.hinz.ideamap.stt.TranscriptionBus
import com.hinz.ideamap.stt.TranscriptionController
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

internal const val BATCH_PREFERENCES = "batch-maps"
internal const val BATCH_SELECTION = "selected-recordings"

@Composable
internal fun BatchMapsScreen(
    app: IdeaMapApp,
    onBack: () -> Unit,
    onOpen: (Session, BatchStage) -> Unit,
    onModels: () -> Unit,
) {
    val prefs = remember(app) { app.getSharedPreferences(BATCH_PREFERENCES, 0) }
    var selected by remember(prefs) { mutableStateOf(prefs.getStringSet(BATCH_SELECTION, emptySet()).orEmpty().toSet()) }
    val sessions by app.repository.sessions.collectAsStateWithLifecycle(initialValue = null)
    val cleanups by app.cleanup.observe().collectAsStateWithLifecycle(initialValue = null)
    val drafts by app.redactions.drafts.collectAsStateWithLifecycle(initialValue = null)
    val transcription by TranscriptionBus.state.collectAsStateWithLifecycle()
    val cleanup by CleanupBus.state.collectAsStateWithLifecycle()
    val download by DownloadBus.state.collectAsStateWithLifecycle()
    val capture by CaptureBus.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val local = remember(app) { BatchLocalModels(app, TranscriptionController(app), CleanupController(app)) }
    val failures = remember { mutableStateMapOf<String, String>() }
    var job by remember { mutableStateOf<Job?>(null) }
    var running by remember { mutableStateOf(false) }
    var currentId by remember { mutableStateOf<String?>(null) }
    val deviceBusy = transcription.busy || cleanup.busy || download.busy || capture.phase != CapturePhase.IDLE

    fun select(ids: Set<String>) {
        selected = ids
        prefs.edit().putStringSet(BATCH_SELECTION, ids).apply()
    }

    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) job?.cancel()
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            job?.cancel()
        }
    }
    BackHandler { job?.cancel(); onBack() }

    val rows = remember(sessions, cleanups, drafts, selected) {
        val cleanupById = cleanups.orEmpty().associateBy { it.sessionId }
        val draftById = drafts.orEmpty().associateBy { it.sessionId }
        sessions.orEmpty().filter { it.status != RecordingStatus.RECORDING && it.durationMs > 0 }.mapNotNull { session ->
            val draft = draftById[session.id]
            val stage = batchStage(session, cleanupById[session.id], draft)
            if (stage == BatchStage.MAP_READY && session.id !in selected) null
            else BatchRow(session, stage, draft?.error)
        }.sortedByDescending { it.session.id in selected }
    }

    val loaded = sessions != null && cleanups != null && drafts != null
    val existingIds = remember(sessions) { sessions.orEmpty().map { it.id }.toSet() }
    LaunchedEffect(loaded, existingIds) {
        if (loaded && selected.any { it !in existingIds }) select(selected.intersect(existingIds))
    }

    val chosen = rows.filter { it.session.id in selected }
    val ready = chosen.filter { it.stage.step(allowRetry = false) != null && it.session.id !in failures }
    val speechReady = app.models.ready(ModelCatalog.speech)
    val privacyReady = app.models.ready(local.privacyModel)
    fun installed(step: BatchStep?) = when (step) {
        BatchStep.TRANSCRIBE -> speechReady
        BatchStep.SCAN -> privacyReady
        null -> false
    }
    val runnable = ready.filter { installed(it.stage.step(allowRetry = false)) }
    val needsDownload = chosen.any { row -> row.stage.step(allowRetry = true)?.let { !installed(it) } == true }

    fun start(ids: List<String>, allowRetry: Boolean) {
        if (running || deviceBusy || !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return
        running = true
        job = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                prepareBatch(ids, allowRetry, stage = local::stage, execute = { id, step ->
                    currentId = id
                    failures.remove(id)
                    local.execute(id, step)
                }, onFailure = { id, error ->
                    failures[id] = error.message ?: "Local preparation failed. You can retry this recording."
                })
            } finally {
                currentId = null
                running = false
            }
        }
    }

    Scaffold { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 24.dp)) {
            TextButton(onClick = { job?.cancel(); onBack() }) { Text("← All recordings") }
            Text("Batch maps", style = MaterialTheme.typography.headlineSmall)
            if (loaded && chosen.isNotEmpty()) {
                val saved = chosen.count { it.stage == BatchStage.MAP_READY }
                Text(chosen.size.toString() + " selected · " + saved + if (saved == 1) " map ready" else " maps ready",
                    style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 4.dp))
            }
            LazyColumn(
                modifier = Modifier.fillMaxWidth().weight(1f),
                contentPadding = PaddingValues(vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item("batch-controls") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Select recordings to prepare one at a time. Review each transcript and approve each privacy preview separately.")
                        if (loaded && chosen.isNotEmpty()) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = { start(runnable.map { it.session.id }, allowRetry = false) },
                                    enabled = !running && !deviceBusy && runnable.isNotEmpty(),
                                ) { Text("Prepare selected") }
                                if (running) TextButton(onClick = { job?.cancel() }) { Text("Pause batch") }
                            }
                            if (running) Text("Keep IdeaMap open to start the next recording. The current step can finish in the background.")
                            if (needsDownload) TextButton(enabled = !running && !deviceBusy, onClick = onModels) {
                                Text("Get required local models")
                            }
                            TextButton(enabled = !running, onClick = { select(emptySet()) }) { Text("Clear selection") }
                        }
                        if (!loaded) LinearProgressIndicator(Modifier.fillMaxWidth())
                        else if (rows.isEmpty()) Text("Record a new note to start a batch.")
                    }
                }
                items(rows, key = { it.session.id }) { row ->
                    val id = row.session.id
                    val checked = id in selected
                    val activeTranscription = transcription.busy && transcription.sessionId == id
                    val activeCleanup = cleanup.busy && cleanup.id == id
                    val progress = when {
                        activeTranscription -> "Transcribing · " + transcription.progress + "%"
                        activeCleanup -> cleanup.message ?: "Preparing locally"
                        id == currentId -> "Preparing locally"
                        else -> null
                    }
                    val transientError = failures[id].takeIf { row.stage.step(allowRetry = true) != null }
                    val canRetry = row.stage in setOf(BatchStage.TRANSCRIPTION_RETRY, BatchStage.SCAN_RETRY) || transientError != null
                    OutlinedCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                            Row(
                                Modifier.fillMaxWidth().padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                val name = row.session.displayName()
                                Checkbox(
                                    checked = checked,
                                    onCheckedChange = { select(if (it) selected + id else selected - id) },
                                    enabled = !running,
                                    modifier = Modifier.semantics { contentDescription = "Select " + name },
                                )
                                Column(Modifier.weight(1f).padding(start = 10.dp)) {
                                    Text(name, style = MaterialTheme.typography.titleMedium)
                                    Text(progress ?: if (transientError != null) "Local preparation needs a retry" else row.stage.label)
                                }
                            }
                            if (checked) {
                                val error = transientError ?: when (row.stage) {
                                    BatchStage.TRANSCRIPTION_RETRY -> row.session.transcriptionError
                                    BatchStage.SCAN_RETRY, BatchStage.SEND_RETRY -> row.error
                                    else -> null
                                }
                                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                                if (canRetry && installed(row.stage.step(allowRetry = true))) {
                                    TextButton(enabled = !running && !deviceBusy, onClick = { start(listOf(id), allowRetry = true) }) {
                                        Text("Retry local preparation")
                                    }
                                }
                                val action = when (row.stage) {
                                    BatchStage.REVIEW_TRANSCRIPT -> "Review transcript"
                                    BatchStage.REVIEW_PREVIEW -> "Review preview"
                                    BatchStage.SEND_RETRY -> "Review send failure"
                                    BatchStage.MAP_READY -> "Open saved map"
                                    BatchStage.QUEUED, BatchStage.SENDING -> "View send status"
                                    BatchStage.NO_SPEECH -> "Open transcript"
                                    else -> null
                                }
                                if (action != null) TextButton(enabled = !running, onClick = { onOpen(row.session, row.stage) }) { Text(action) }
                            }
                        }
                    }
                }
            }
        }
    }
}

private data class BatchRow(val session: Session, val stage: BatchStage, val error: String?)
