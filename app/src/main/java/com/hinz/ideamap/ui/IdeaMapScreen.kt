package com.hinz.ideamap.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaPlayer
import androidx.core.net.toUri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.text.selection.SelectionContainer
import com.hinz.ideamap.stt.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hinz.ideamap.IdeaMapApp
import com.hinz.ideamap.R
import com.hinz.ideamap.audio.*
import com.hinz.ideamap.batch.BatchStage
import com.hinz.ideamap.render.MindMapActivity
import com.hinz.ideamap.data.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import java.io.File
import java.text.SimpleDateFormat
import java.util.*

private val liveRed = Color(0xFFF47176)

fun duration(value: Long): String { val seconds = value / 1000; return "%02d:%02d".format(seconds / 60, seconds % 60) }
private fun date(value: Long) = SimpleDateFormat("EEE d MMM, HH:mm", Locale.getDefault()).format(Date(value))

@Composable
fun IdeaMapScreen(app: IdeaMapApp) {
    val context = LocalContext.current
    val recorder = remember { ServiceRecorder(app) }
    val transcriber = remember { TranscriptionController(app) }
    val transcription by TranscriptionBus.state.collectAsStateWithLifecycle()
    val redactionAction by app.redactionActions.state.collectAsStateWithLifecycle()
    val reviewSave by app.reviewedDrafts.state.collectAsStateWithLifecycle()
    val cleanup by com.hinz.ideamap.cleanup.CleanupBus.state.collectAsStateWithLifecycle()
    val download by com.hinz.ideamap.models.DownloadBus.state.collectAsStateWithLifecycle()
    var showSettings by rememberSaveable { mutableStateOf(false) }
    val tabStates = rememberSaveableStateHolder()
    var showModels by rememberSaveable { mutableStateOf(false) }
    val capture by recorder.state.collectAsStateWithLifecycle()
    val sessions by app.repository.sessions.collectAsStateWithLifecycle(initialValue = emptyList())
    var showGemini by rememberSaveable { mutableStateOf(false) }
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    var showBatch by rememberSaveable { mutableStateOf(false) }
    var batchDetailTab by rememberSaveable { mutableStateOf<Int?>(null) }

    fun closeRecording() {
        selectedId = null
        if (batchDetailTab != null) {
            batchDetailTab = null
            showBatch = true
        }
    }
    val scope = rememberCoroutineScope()
    var pendingDeleteId by rememberSaveable { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf(false) }
    var renameId by rememberSaveable { mutableStateOf<String?>(null) }
    var renameText by rememberSaveable { mutableStateOf("") }
    var renaming by remember { mutableStateOf(false) }
    var renameError by remember { mutableStateOf<String?>(null) }
    fun beginRename(session: Session) { renameText = session.name.orEmpty(); renameError = null; renameId = session.id }
    var message by rememberSaveable { mutableStateOf<String?>(null) }
    var initialized by remember { mutableStateOf(false) }
    var initializationError by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(app) {
        try { app.ready.await(); initialized = true }
        catch (e: Exception) { initializationError = "Cannot open your recordings: ${e.message}. Reopen the app to retry." }
    }
    val recordingBusy = capture.phase != CapturePhase.IDLE
    val busy = recordingBusy || transcription.busy || cleanup.busy || download.busy
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) recorder.start() else message = "Microphone permission is needed to record. Enable it in app settings."
    }
    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) message = "Notifications are disabled. You can still stop recording inside IdeaMap."
    }
    var notificationAsked by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(initialized) {
        if (initialized && Build.VERSION.SDK_INT >= 33 && !notificationAsked &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            notificationAsked = true; notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    val selected = sessions.firstOrNull { it.id == selectedId }
    var detailTab by rememberSaveable(selectedId) { mutableIntStateOf(batchDetailTab ?: if (selected?.transcriptionStatus == TranscriptionStatus.DONE) 1 else 0) }
    var recordingMenuOpen by remember(selectedId) { mutableStateOf(false) }
    val listState = rememberLazyListState()
    LaunchedEffect(selectedId, detailTab) { listState.scrollToItem(0) }
    val pendingDelete = sessions.firstOrNull { it.id == pendingDeleteId }
    val canShowNamingPrompt = !showModels && !showGemini && !showSettings && !showBatch &&
        renameId == null && pendingDeleteId == null && !deleting
    val savedSessionId = capture.savedSessionId
    LaunchedEffect(savedSessionId, canShowNamingPrompt) {
        if (savedSessionId != null && canShowNamingPrompt && CaptureBus.acknowledgeSavedSession(savedSessionId)) {
            renameText = ""
            renameError = null
            renameId = savedSessionId
        }
    }
    BackHandler(selectedId != null && !deleting) { closeRecording() }
    MaterialTheme(colorScheme = midnightAndIce) {
        if (showModels) { LocalModelsScreen(app, onBack = { showModels = false }); return@MaterialTheme }
        if (showGemini) { GeminiTestScreen(app, onBack = { showGemini = false }); return@MaterialTheme }
        if (showSettings) { SettingsScreen(app, onBack = { showSettings = false }, onModels = { showModels = true }, onGoogle = { showGemini = true }, canConfigure = initialized && !busy && !deleting); return@MaterialTheme }
        if (showBatch) {
            tabStates.SaveableStateProvider("batch-maps") {
                BatchMapsScreen(app, onBack = { showBatch = false }, onOpen = { session, stage ->
                    if (stage == BatchStage.MAP_READY) {
                        context.startActivity(Intent(context, MindMapActivity::class.java).putExtra(MindMapActivity.SESSION_ID, session.id))
                    } else {
                        batchDetailTab = if (stage.openMapTab) 2 else 1
                        selectedId = session.id
                        showBatch = false
                    }
                }, onModels = { showModels = true })
            }
            return@MaterialTheme
        }
        if (renameId != null) AlertDialog(
            onDismissRequest = { if (!renaming) renameId = null },
            title = { Text("Name recording") },
            text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = renameText, onValueChange = { if (it.length <= 120) renameText = it }, singleLine = true,
                    enabled = !renaming, label = { Text("Recording name") }, supportingText = { Text("${renameText.length}/120 · Leave blank to use the default title") })
                renameError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            } },
            confirmButton = { TextButton(enabled = !renaming, onClick = {
                val id = renameId ?: return@TextButton
                renaming = true
                scope.launch {
                    try { app.repository.rename(id, renameText); renameId = null }
                    catch (e: CancellationException) { throw e }
                    catch (e: Exception) { renameError = e.message ?: "Could not save the name." }
                    finally { renaming = false }
                }
            }) { Text(if (renaming) "Saving…" else "Save name") } },
            dismissButton = { TextButton(enabled = !renaming, onClick = { renameId = null }) { Text("Cancel") } },
        )
        if (pendingDelete != null) AlertDialog(
            onDismissRequest = { pendingDeleteId = null },
            title = { Text("Delete recording?") },
            text = { Text("Permanently delete the recording from ${date(pendingDelete.createdAt)} (${duration(pendingDelete.durationMs)}) and its audio from this phone? This cannot be undone.") },
            confirmButton = {
                TextButton(onClick = {
                    pendingDeleteId = null
                    deleting = true
                    scope.launch {
                        try {
                            app.repository.delete(pendingDelete.id)
                            app.clearMapViews(pendingDelete.id)
                            if (selectedId == pendingDelete.id) closeRecording()
                            message = null
                        } catch (e: CancellationException) { throw e }
                        catch (e: Exception) { message = e.message ?: "Could not delete this recording. Try again." }
                        finally { deleting = false }
                    }
                }, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { pendingDeleteId = null }) { Text("Cancel") } },
        )
        Scaffold { padding ->
            LazyColumn(Modifier.fillMaxSize().padding(padding).padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(if (selected == null) 0.dp else 16.dp), state = listState) {
                item {
                    Spacer(Modifier.height(12.dp))
                    if (selected == null) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("IdeaMap", style = MaterialTheme.typography.headlineLarge, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (sessions.any { it.durationMs > 0 && it.status != RecordingStatus.RECORDING }) {
                                TextButton(enabled = initialized && !deleting, onClick = { showBatch = true }) { Text("Batch maps") }
                            }
                            IconButton(enabled = initialized && !deleting, onClick = { showSettings = true }) {
                                Icon(painterResource(R.drawable.ic_settings), contentDescription = "Settings")
                            }
                        }
                    } else {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            TextButton(onClick = { closeRecording() }, enabled = !deleting, modifier = Modifier.weight(1f, fill = false)) {
                                Text(if (batchDetailTab != null) "← Batch maps" else "← All recordings")
                            }
                            Box {
                                IconButton(onClick = { recordingMenuOpen = true }, enabled = initialized && !deleting) {
                                    Icon(painterResource(R.drawable.ic_more), contentDescription = "Recording options")
                                }
                                DropdownMenu(expanded = recordingMenuOpen, onDismissRequest = { recordingMenuOpen = false }) {
                                    DropdownMenuItem(
                                        text = { Text("Rename") },
                                        enabled = selected.status != RecordingStatus.RECORDING,
                                        onClick = { recordingMenuOpen = false; beginRename(selected) },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Delete recording", color = if (busy) Color.Unspecified else MaterialTheme.colorScheme.error) },
                                        enabled = !busy && selected.status != RecordingStatus.RECORDING,
                                        onClick = { recordingMenuOpen = false; pendingDeleteId = selected.id },
                                    )
                                }
                            }
                        }
                    }
                }
                val error = initializationError ?: message ?: cleanup.message?.takeIf { !cleanup.busy } ?: transcription.error ?: capture.error
                if (error != null) item {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                        Column(Modifier.padding(16.dp)) {
                            Text(error)
                            if (message?.contains("permission") == true) TextButton(onClick = {
                                context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri()))
                            }) { Text("Open app settings") }
                        }
                    }
                }
                if (cleanup.busy) item(key = "cleanup-progress") {
                    Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp)) {
                        Text(cleanup.message ?: "Cleaning locally…")
                        if (!reviewSave.saving && !redactionAction.busy) TextButton(onClick = { com.hinz.ideamap.cleanup.CleanupController(app).stop() }) { Text("Stop cleanup") }
                        Text("Raw transcript is kept. You can lock the screen or leave the app.")
                    } }
                }
                if (transcription.busy) item {
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(when (transcription.phase) {
                                TranscriptionPhase.STARTING -> "Loading local speech model…"
                                TranscriptionPhase.STOPPING -> "Stopping after the current section…"
                                else -> "Transcribing on this phone · ${transcription.progress}%"
                            }, style = MaterialTheme.typography.titleMedium)
                            if (transcription.phase == TranscriptionPhase.STARTING) LinearProgressIndicator(Modifier.fillMaxWidth())
                            else LinearProgressIndicator(progress = { transcription.progress / 100f }, modifier = Modifier.fillMaxWidth())
                            Text("Completed sections are saved. You can lock the screen or leave the app.")
                            TextButton(onClick = { transcriber.stop() }, enabled = transcription.phase != TranscriptionPhase.STOPPING) { Text("Stop transcription") }
                        }
                    }
                }
                if (selected != null) {
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(selected.name ?: "Recording", style = MaterialTheme.typography.headlineMedium)
                            Text(
                                "${date(selected.createdAt)} · ${duration(selected.durationMs)}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    selected.errorMessage?.let { error -> item { Text(error, color = MaterialTheme.colorScheme.error) } }
                    item {
                        PrimaryTabRow(selectedTabIndex = detailTab) {
                            listOf("Audio", "Transcript", "Map").forEachIndexed { index, label ->
                                Tab(selected = detailTab == index, onClick = { detailTab = index }, text = { Text(label) })
                            }
                        }
                    }
                    item(key = "recording-content-${selected.id}-$detailTab") {
                        tabStates.SaveableStateProvider("${selected.id}:$detailTab") {
                            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                                when (detailTab) {
                                    0 -> {
                                        if (pendingDeleteId != selected.id && !deleting) AudioPlayback(selected, enabled = !busy)
                                        if (selected.transcriptionStatus == TranscriptionStatus.DONE) {
                                            var linked by remember(selected.id) { mutableStateOf(false) }
                                            var fineLinked by remember(selected.id) { mutableStateOf(false) }
                                            LaunchedEffect(selected.id, transcription) {
                                                val status = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                                    val audio = File(selected.audioPath)
                                                    AudioLinks.complete(audio, AudioLinks.read(audio, selected.sampleRate)) to
                                                        AudioLinks.complete(audio, AudioLinks.read(audio, selected.sampleRate, fine = true))
                                                }
                                                linked = status.first
                                                fineLinked = status.second
                                            }
                                            Text(when {
                                                fineLinked -> "Short audio links ready. Matching nodes replay a supporting excerpt."
                                                linked -> "Section links ready. Improve audio links for shorter matching excerpts."
                                                else -> "Build local audio links to replay supporting excerpts from map nodes."
                                            })
                                            if (!fineLinked) OutlinedButton(onClick = { transcriber.start(selected.id, linksOnly = true) }, enabled = initialized && !busy && !deleting) {
                                                Text(if (linked) "Improve audio links locally" else "Build audio links locally")
                                            }
                                        }
                                        OutlinedButton(onClick = { detailTab = 1 }, modifier = Modifier.fillMaxWidth()) {
                                            Text(if (selected.transcriptionStatus == TranscriptionStatus.DONE) "Review transcript" else "Continue to transcript")
                                        }
                                    }
                                    1 -> {
                                        TranscriptPanel(selected, canStart = initialized && !busy && !deleting, onTranscribe = { message = null; transcriber.start(selected.id) })
                                        CleanupPanel(app, selected, canStart = initialized && !busy && !deleting, onModels = { showModels = true }, onMap = { detailTab = 2 })
                                    }
                                    2 -> CleanupPanel(app, selected, canStart = initialized && !busy && !deleting, onModels = { showModels = true }, mapOnly = true, onReview = { detailTab = 1 })
                                }
                            }
                        }
                    }
                } else {
                    item {
                        CaptureControl(
                            capture = capture,
                            enabled = initialized && !transcription.busy && !cleanup.busy && !download.busy && !deleting && savedSessionId == null,
                            transcriptionBusy = transcription.busy,
                            onCapture = {
                                message = null
                                if (recordingBusy) recorder.stop()
                                else if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) recorder.start()
                                else permission.launch(Manifest.permission.RECORD_AUDIO)
                            },
                        )
                    }
                    item {
                        Text("Recordings", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(bottom = 8.dp))
                    }
                    if (sessions.isEmpty()) item {
                        Text("Your recordings will appear here.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    items(sessions, key = { it.id }) { session ->
                        RecordingRow(session, capture.elapsedMs, enabled = !deleting, onOpen = { selectedId = session.id })
                    }
                }
                item { Spacer(Modifier.height(24.dp)) }
            }
        }
    }
}

@Composable
private fun CaptureControl(capture: CaptureState, enabled: Boolean, transcriptionBusy: Boolean, onCapture: () -> Unit) {
    val live = capture.phase == CapturePhase.RECORDING
    val saving = capture.phase == CapturePhase.STOPPING
    val label = when (capture.phase) {
        CapturePhase.IDLE -> "Record"
        CapturePhase.STARTING -> "Starting…"
        CapturePhase.RECORDING -> "Stop recording"
        CapturePhase.STOPPING -> "Saving…"
    }
    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 24.dp, bottom = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (live) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Spacer(Modifier.size(9.dp).background(liveRed, CircleShape))
                Text("Recording", style = MaterialTheme.typography.titleMedium)
            }
        }
        if (live || saving) Text(duration(capture.elapsedMs), style = MaterialTheme.typography.displayLarge)
        Button(
            onClick = onCapture,
            enabled = enabled && (live || capture.phase == CapturePhase.IDLE),
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
        ) {
            if (live) {
                Spacer(Modifier.size(15.dp).background(MaterialTheme.colorScheme.onPrimary))
                Spacer(Modifier.width(12.dp))
            } else if (capture.phase == CapturePhase.IDLE) {
                Icon(painterResource(R.drawable.ic_mic), contentDescription = null, modifier = Modifier.size(24.dp))
                Spacer(Modifier.width(8.dp))
            }
            Text(label, style = MaterialTheme.typography.titleMedium)
        }
        val hint = when {
            live -> "Audio stays on this phone"
            transcriptionBusy -> "Recording is available after transcription stops"
            else -> null
        }
        if (hint != null) Text(hint, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun RecordingRow(session: Session, elapsedMs: Long, enabled: Boolean, onOpen: () -> Unit) {
    val status = when {
        session.errorMessage != null || session.status == RecordingStatus.INTERRUPTED -> "Recording interrupted"
        session.status == RecordingStatus.RECORDING -> "Recording"
        session.transcriptionStatus == TranscriptionStatus.CANCELLED ||
            session.transcriptionStatus == TranscriptionStatus.INTERRUPTED -> "Transcription paused"
        session.transcriptionStatus == TranscriptionStatus.FAILED -> "Transcription failed"
        else -> null
    }
    Row(
        modifier = Modifier.fillMaxWidth().clickable(enabled = enabled, role = Role.Button, onClick = onOpen)
            .heightIn(min = 56.dp).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                session.name ?: "Recording · ${date(session.createdAt)}",
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (status != null) Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(
            duration(if (session.status == RecordingStatus.RECORDING) elapsedMs else session.durationMs),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Icon(painterResource(R.drawable.ic_chevron_right), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
}

@Composable
private fun AudioPlayback(session: Session, enabled: Boolean) {
    var player by remember(session.id) { mutableStateOf<MediaPlayer?>(null) }
    var playing by remember(session.id) { mutableStateOf(false) }
    var position by remember(session.id) { mutableLongStateOf(0) }
    var error by remember(session.id) { mutableStateOf<String?>(null) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(session.id, lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) { player?.pause(); playing = false }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); player?.release(); player = null }
    }
    LaunchedEffect(enabled) { if (!enabled) { player?.pause(); playing = false } }
    LaunchedEffect(playing) { while (playing) { position = player?.currentPosition?.toLong() ?: 0; delay(250) } }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            FilledIconButton(
                enabled = enabled && session.status != RecordingStatus.RECORDING && session.durationMs > 0,
                onClick = {
                    try {
                        if (playing) { player?.pause(); playing = false }
                        else {
                            if (player == null) {
                                check(File(session.audioPath).isFile) { "The audio file is missing." }
                                val created = MediaPlayer()
                                try {
                                    created.setDataSource(session.audioPath); created.prepare()
                                    created.setOnCompletionListener { playing = false; position = 0; it.seekTo(0) }
                                    created.setOnErrorListener { _, _, _ -> error = "Audio playback failed."; playing = false; true }
                                    player = created
                                } catch (e: Exception) { created.release(); throw e }
                            }
                            player?.start(); playing = true; error = null
                        }
                    } catch (e: Exception) { error = e.message ?: "Cannot play this audio."; playing = false }
                },
            ) {
                Icon(
                    painterResource(if (playing) R.drawable.ic_pause else R.drawable.ic_play),
                    contentDescription = if (playing) "Pause" else "Play recording",
                )
            }
            Column(Modifier.weight(1f)) {
                val durationMs = session.durationMs.coerceAtLeast(1).toFloat()
                Slider(
                    value = position.toFloat().coerceIn(0f, durationMs),
                    onValueChange = { position = it.toLong(); player?.seekTo(it.toInt()) },
                    valueRange = 0f..durationMs,
                    enabled = enabled && player != null,
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(duration(position), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(duration(session.durationMs), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (!enabled) Text("Playback is available after recording or transcription stops.")
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    }
}


@Composable
private fun TranscriptPanel(session: Session, canStart: Boolean, onTranscribe: () -> Unit) {
    val complete = session.transcriptionStatus == TranscriptionStatus.DONE
    val text = session.rawTranscript

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (!complete) {
                Text(
                    when {
                        session.transcriptionStatus == TranscriptionStatus.RUNNING -> "Transcribing on this phone"
                        session.status == RecordingStatus.RECORDING -> "Recording in progress"
                        session.durationMs <= 0 -> "No audio available"
                        else -> "Transcribe on this phone"
                    },
                    style = MaterialTheme.typography.titleMedium,
                )
                if (session.status != RecordingStatus.RECORDING && session.durationMs > 0 &&
                    session.transcriptionStatus != TranscriptionStatus.RUNNING
                ) {
                    Button(onClick = onTranscribe, enabled = canStart, modifier = Modifier.fillMaxWidth()) {
                        Text(when {
                            session.transcribedFrames > 0 -> "Resume transcription"
                            session.transcriptionStatus == TranscriptionStatus.NOT_STARTED -> "Transcribe"
                            else -> "Retry transcription"
                        })
                    }
                }
            }
            session.transcriptionError?.let { Text(it, color = MaterialTheme.colorScheme.error) }

            if (!text.isNullOrBlank()) {
                Text(
                    if (complete) "Original transcript" else "Saved partial transcript",
                    style = MaterialTheme.typography.titleMedium,
                )
                var expanded by rememberSaveable(session.id) { mutableStateOf(false) }
                var overflow by remember(session.id, text) { mutableStateOf(false) }
                SelectionContainer {
                    Text(
                        text,
                        style = MaterialTheme.typography.bodyLarge,
                        maxLines = if (expanded) Int.MAX_VALUE else 4,
                        overflow = TextOverflow.Ellipsis,
                        onTextLayout = { if (!expanded) overflow = it.hasVisualOverflow },
                    )
                }
                if (overflow || expanded) {
                    TextButton(onClick = { expanded = !expanded }) {
                        Text(if (expanded) "Show less" else "Read full original transcript")
                    }
                }
            } else if (complete) {
                Text("No speech was recognized.", style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}
