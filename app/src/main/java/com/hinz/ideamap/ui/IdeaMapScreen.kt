package com.hinz.ideamap.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.net.toUri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import com.hinz.ideamap.stt.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hinz.ideamap.IdeaMapApp
import com.hinz.ideamap.R
import com.hinz.ideamap.audio.*
import com.hinz.ideamap.batch.BatchStage
import com.hinz.ideamap.data.*
import com.hinz.ideamap.render.MindMapActivity
import com.hinz.ideamap.render.TranscriptMarkdown
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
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
    val loadedSessions by app.repository.sessions.collectAsStateWithLifecycle(initialValue = null)
    val sessions = loadedSessions.orEmpty()
    var showGemini by rememberSaveable { mutableStateOf(false) }
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    var showLibrary by rememberSaveable { mutableStateOf(false) }
    var selectingRecent by rememberSaveable { mutableStateOf(false) }
    var selectedRecent by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    fun clearRecentSelection() {
        selectingRecent = false
        selectedRecent = arrayListOf()
    }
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
    var pendingDeleteIds by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    val deletion by app.recordingDeletion.state.collectAsStateWithLifecycle()
    val deleting = deletion.busy
    var deletionMessage by rememberSaveable { mutableStateOf<String?>(null) }
    var failedDeletionIds by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    LaunchedEffect(deletion.result, loadedSessions != null) {
        if (loadedSessions == null) return@LaunchedEffect
        val result = deletion.result ?: return@LaunchedEffect
        if (selectedId?.let { it in result.removed } == true) closeRecording()
        selectedRecent = ArrayList(selectedRecent.filterNot { it in result.removed })
        if (result.failures.isEmpty()) clearRecentSelection()
        failedDeletionIds = ArrayList(result.failures.keys)
        val titles = sessions.associate { it.id to recordingTitle(it) }
        deletionMessage = result.failures.entries.takeIf { it.isNotEmpty() }?.joinToString(
            separator = "\n", prefix = "Could not delete:\n",
        ) { (id, reason) -> (titles[id] ?: "Recording") + " · " + reason }
        app.recordingDeletion.acknowledge(result)
    }
    var renameId by rememberSaveable { mutableStateOf<String?>(null) }
    var namingNew by rememberSaveable { mutableStateOf(false) }
    val nameFocus = remember { FocusRequester() }
    var renameText by rememberSaveable { mutableStateOf("") }
    var renaming by remember { mutableStateOf(false) }
    var renameError by remember { mutableStateOf<String?>(null) }
    fun beginRename(session: Session) { namingNew = false; renameText = session.name.orEmpty(); renameError = null; renameId = session.id }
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
    val exportRecording = rememberRecordingExporter(app)
    val hasMap: Boolean
    val hasReviewedTranscript: Boolean
    if (selected != null) {
        val drafts by app.redactions.drafts.collectAsStateWithLifecycle(initialValue = emptyList())
        val cleanupResults by remember(app) { app.cleanup.observe() }
            .collectAsStateWithLifecycle(initialValue = emptyList())
        hasMap = drafts.any { it.sessionId == selected.id && it.state == "SUCCEEDED" && !it.resultJson.isNullOrBlank() }
        val savedTranscript = cleanupResults.firstOrNull { it.sessionId == selected.id }
        hasReviewedTranscript = remember(selected, savedTranscript) {
            TranscriptMarkdown.selected(selected, savedTranscript) != null
        }
    } else {
        hasMap = false
        hasReviewedTranscript = false
    }
    var showExport by rememberSaveable(selectedId) { mutableStateOf(false) }
    val exportEnabled = initialized && !deleting && !busy && selected?.status != RecordingStatus.RECORDING
    var detailTab by rememberSaveable(selectedId) { mutableIntStateOf(batchDetailTab ?: if (selected?.transcriptionStatus == TranscriptionStatus.DONE) 1 else 0) }
    var recordingMenuOpen by remember(selectedId) { mutableStateOf(false) }
    val listState = rememberLazyListState()
    LaunchedEffect(selectedId) { listState.scrollToItem(0) }
    val pendingDeletes = sessions.filter { it.id in pendingDeleteIds }
    val recent = sessions.filter { it.status != RecordingStatus.RECORDING }.take(5)
    LaunchedEffect(recent, deleting, loadedSessions != null) {
        val shown = recent.mapTo(mutableSetOf()) { it.id }
        if (!deleting && loadedSessions != null) {
            val retained = selectedRecent.filter { it in shown }
            if (retained.size != selectedRecent.size) selectedRecent = ArrayList(retained)
        }
    }
    val canShowNamingPrompt = !showModels && !showGemini && !showSettings && !showBatch &&
        renameId == null && pendingDeleteIds.isEmpty() && !deleting
    val savedSessionId = capture.savedSessionId
    LaunchedEffect(savedSessionId, canShowNamingPrompt) {
        if (savedSessionId != null && canShowNamingPrompt && CaptureBus.acknowledgeSavedSession(savedSessionId)) {
            renameText = ""
            renameError = null
            namingNew = true
            renameId = savedSessionId
        }
    }
    BackHandler(selectedId != null && !deleting) { closeRecording() }
    BackHandler(selectingRecent && selectedId == null && !showLibrary && !showBatch &&
        !showSettings && !showModels && !showGemini && !deleting) { clearRecentSelection() }
    MaterialTheme(colorScheme = midnightAndIce) {
        if (showModels) { LocalModelsScreen(app, onBack = { showModels = false }); return@MaterialTheme }
        if (showGemini) { GeminiTestScreen(app, onBack = { showGemini = false }); return@MaterialTheme }
        if (showSettings) { SettingsScreen(app, onBack = { showSettings = false }, onModels = { showModels = true }, onGoogle = { showGemini = true }, canConfigure = initialized && !busy && !deleting); return@MaterialTheme }
        if (showBatch) {
            tabStates.SaveableStateProvider("batch-maps") {
                BatchMapsScreen(app, onBack = { showBatch = false }, onOpen = { session, stage ->
                    batchDetailTab = if (stage == BatchStage.MAP_READY || stage.openMapTab) 2 else 1
                    selectedId = session.id
                    showBatch = false
                }, onModels = { showModels = true })
            }
            return@MaterialTheme
        }
        if (showExport && selected != null) {
            RecordingExportDialog(
                hasMap = hasMap && exportEnabled,
                hasTranscript = hasReviewedTranscript && exportEnabled,
                onExport = { content, format ->
                    showExport = false
                    exportRecording(selected.id, content, format)
                },
                onPng = {
                    showExport = false
                    context.startActivity(Intent(context, MindMapActivity::class.java)
                        .putExtra(MindMapActivity.SESSION_ID, selected.id)
                        .putExtra(MindMapActivity.OFFER_PNG_EXPORT, true))
                },
                onDismiss = { showExport = false },
            )
        }
        if (renameId != null) AlertDialog(
            onDismissRequest = { if (!renaming) renameId = null },
            title = { Text("Name recording") },
            text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = renameText, onValueChange = { if (it.length <= 120) renameText = it }, singleLine = true,
                    enabled = !renaming, modifier = Modifier.focusRequester(nameFocus), label = { Text("Recording name") }, supportingText = { Text("${renameText.length}/120 · Leave blank to use the default title") })
                LaunchedEffect(renameId) { nameFocus.requestFocus() }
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
            dismissButton = { TextButton(enabled = !renaming, onClick = { renameId = null }) { Text(if (namingNew) "Skip" else "Cancel") } },
        )
        if (pendingDeletes.isNotEmpty()) AlertDialog(
            onDismissRequest = { pendingDeleteIds = arrayListOf() },
            title = {
                Text(if (pendingDeletes.size == 1) "Delete recording?" else "Delete " + pendingDeletes.size + " recordings?")
            },
            text = {
                val scrollState = rememberScrollState()
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (scrollState.canScrollForward || scrollState.canScrollBackward) {
                        Text("Scroll to review recordings", style = MaterialTheme.typography.labelLarge)
                    }
                    Column(
                        Modifier.fillMaxWidth().heightIn(max = 360.dp).verticalScroll(scrollState),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text("This permanently deletes these recordings and their audio. Merged maps keep their content. Links to deleted audio stop working.")
                        pendingDeletes.forEach { session ->
                            Text(listOfNotNull(session.name, date(session.createdAt), duration(session.durationMs)).joinToString(" · "))
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !busy && !deleting,
                    onClick = {
                        if (app.recordingDeletion.start(pendingDeletes.map { it.id })) {
                            pendingDeleteIds = arrayListOf()
                            deletionMessage = null
                            failedDeletionIds = arrayListOf()
                        }
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { pendingDeleteIds = arrayListOf() }) { Text("Cancel") } },
        )
        if (showLibrary && selectedId == null) {
            tabStates.SaveableStateProvider("recording-library") {
                RecordingLibraryScreen(
                    app = app,
                    sessions = loadedSessions,
                    actionsEnabled = initialized && !busy,
                    deleting = deleting,
                    onHome = { showLibrary = false },
                    onOpen = { selectedId = it.id },
                    onDelete = { pendingDeleteIds = ArrayList(it) },
                    failedDeletionIds = failedDeletionIds.toSet(),
                    deleteMessage = deletionMessage,
                )
            }
            return@MaterialTheme
        }
        Scaffold(bottomBar = {
            if (selectedId == null) {
                if (selectingRecent) {
                    SelectionActions(
                        selectedCount = selectedRecent.size,
                        enabled = initialized && !busy && !deleting,
                        onDelete = { pendingDeleteIds = ArrayList(selectedRecent) },
                    )
                } else {
                    RecordingDestinations(
                        librarySelected = false,
                        enabled = initialized && !deleting,
                        onOtherDestination = { showLibrary = true },
                    )
                }
            }
        }) { padding ->
            LazyColumn(Modifier.fillMaxSize().padding(padding).padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(if (selected == null) 0.dp else 16.dp), state = listState) {
                item {
                    Spacer(Modifier.height(12.dp))
                    if (selected == null) {
                        HomeHeader(
                            hasBatchMaps = sessions.any { it.durationMs > 0 && it.status != RecordingStatus.RECORDING },
                            enabled = initialized && !deleting,
                            onBatchMaps = { clearRecentSelection(); showBatch = true },
                            onSettings = { clearRecentSelection(); showSettings = true },
                        )
                    } else {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            TextButton(onClick = { closeRecording() }, enabled = !deleting, modifier = Modifier.weight(1f, fill = false)) {
                                Text(when { batchDetailTab != null -> "← Batch maps"; showLibrary -> "← Library"; else -> "← All recordings" })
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
                                        text = { Text("Export…") },
                                        enabled = exportEnabled && (hasMap || hasReviewedTranscript),
                                        onClick = { recordingMenuOpen = false; showExport = true },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Delete recording", color = if (busy) Color.Unspecified else MaterialTheme.colorScheme.error) },
                                        enabled = !busy && selected.status != RecordingStatus.RECORDING,
                                        onClick = { recordingMenuOpen = false; pendingDeleteIds = arrayListOf(selected.id) },
                                    )
                                }
                            }
                        }
                    }
                }
                val error = initializationError ?: message ?: deletionMessage ?: cleanup.message?.takeIf { !cleanup.busy } ?: transcription.error ?: capture.error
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
                    item(key = "recording-detail-" + selected.id) {
                        RecordingDetailContent(
                            app = app,
                            session = selected,
                            sessions = sessions,
                            tab = detailTab,
                            onTab = { detailTab = it },
                            enabled = initialized && !busy && !deleting && selected.id !in pendingDeleteIds,
                            onTranscribe = { message = null; transcriber.start(selected.id) },
                            onImproveAudio = { transcriber.start(selected.id, linksOnly = true) },
                            onModels = { showModels = true },
                            canExportTranscript = exportEnabled && hasReviewedTranscript,
                            onExportTranscript = {
                                exportRecording(selected.id, RecordingExportContent.TRANSCRIPT, RecordingExportFormat.OBSIDIAN)
                            },
                        )
                    }
                } else {
                    item {
                        CaptureControl(
                            capture = capture,
                            enabled = initialized && !transcription.busy && !cleanup.busy && !download.busy && !deleting && savedSessionId == null,
                            transcriptionBusy = transcription.busy,
                            onCapture = {
                                message = null
                                clearRecentSelection()
                                if (recordingBusy) recorder.stop()
                                else if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) recorder.start()
                                else permission.launch(Manifest.permission.RECORD_AUDIO)
                            },
                        )
                    }
                    item {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("Recent recordings", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                            if (selectingRecent || recent.any { it.deletableFromLibrary() }) {
                                TextButton(enabled = !deleting && (selectingRecent || initialized && !busy), onClick = {
                                    if (selectingRecent) clearRecentSelection() else selectingRecent = true
                                }) { Text(if (selectingRecent) "Done" else "Select") }
                            }
                        }
                    }
                    if (recent.isEmpty()) item {
                        Text("Your recordings will appear here.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    items(recent, key = { it.id }) { session ->
                        RecordingRow(
                            session, capture.elapsedMs,
                            enabled = !deleting && (!selectingRecent || !busy && session.deletableFromLibrary()),
                            checked = if (selectingRecent) session.id in selectedRecent else null,
                            contextLabel = if (session.id in failedDeletionIds) "Deletion needs attention" else null,
                            onOpen = {
                                if (selectingRecent) {
                                    val id = session.id
                                    selectedRecent = ArrayList(if (id in selectedRecent) selectedRecent - id else selectedRecent + id)
                                } else selectedId = session.id
                            },
                        )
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HomeHeader(hasBatchMaps: Boolean, enabled: Boolean, onBatchMaps: () -> Unit, onSettings: () -> Unit) {
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Text("IdeaMap", style = MaterialTheme.typography.headlineLarge)
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (hasBatchMaps) {
                TextButton(enabled = enabled, onClick = onBatchMaps) { Text("Batch maps") }
            }
            IconButton(enabled = enabled, onClick = onSettings) {
                Icon(painterResource(R.drawable.ic_settings), contentDescription = "Settings")
            }
        }
    }
}

internal fun recordingTitle(session: Session) = session.name ?: "Recording · " + date(session.createdAt)

@Composable
internal fun RecordingRow(
    session: Session,
    elapsedMs: Long,
    enabled: Boolean,
    onOpen: () -> Unit,
    checked: Boolean? = null,
    contextLabel: String? = null,
) {
    val largeText = LocalDensity.current.fontScale >= 1.3f
    val status = when {
        session.errorMessage != null || session.status == RecordingStatus.INTERRUPTED -> "Recording interrupted"
        session.status == RecordingStatus.RECORDING -> "Recording"
        session.transcriptionStatus == TranscriptionStatus.CANCELLED ||
            session.transcriptionStatus == TranscriptionStatus.INTERRUPTED -> "Transcription paused"
        session.transcriptionStatus == TranscriptionStatus.FAILED -> "Transcription failed"
        else -> null
    }
    val interactive = if (checked == null) Modifier.clickable(enabled = enabled, role = Role.Button, onClick = onOpen)
        else Modifier.toggleable(checked, enabled = enabled, role = Role.Checkbox, onValueChange = { onOpen() })
    Row(
        modifier = Modifier.fillMaxWidth().then(interactive).heightIn(min = 56.dp).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (checked != null) Checkbox(checked, onCheckedChange = null, enabled = enabled)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                recordingTitle(session),
                style = MaterialTheme.typography.titleMedium,
                maxLines = if (largeText) Int.MAX_VALUE else 2,
                overflow = if (largeText) TextOverflow.Clip else TextOverflow.Ellipsis,
            )
            if (contextLabel != null) Text(contextLabel, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (status != null) Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(
            duration(if (session.status == RecordingStatus.RECORDING) elapsedMs else session.durationMs),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (checked == null) Icon(painterResource(R.drawable.ic_chevron_right), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
}
