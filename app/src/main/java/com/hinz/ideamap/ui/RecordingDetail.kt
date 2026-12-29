package com.hinz.ideamap.ui

import android.app.Activity
import android.content.Intent
import android.content.res.Configuration
import android.media.MediaPlayer
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hinz.ideamap.IdeaMapApp
import com.hinz.ideamap.R
import com.hinz.ideamap.data.RecordingStatus
import com.hinz.ideamap.data.Session
import com.hinz.ideamap.data.TranscriptionStatus
import com.hinz.ideamap.merge.displayName
import com.hinz.ideamap.render.MapSource
import com.hinz.ideamap.render.MindMapActivity
import com.hinz.ideamap.render.MindMapPanel
import com.hinz.ideamap.stt.AudioLinks
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File

internal enum class DetailPane(val label: String) { AUDIO("Audio"), TRANSCRIPT("Transcript"), MAP("Map") }

private val detailReadingOrder = listOf(DetailPane.MAP, DetailPane.TRANSCRIPT, DetailPane.AUDIO)
private const val MINIMUM_PANE_WIDTH_DP = 292f
private const val PANE_DIVIDER_AND_GAPS_DP = 17f

internal fun detailPaneCapacity(widthDp: Float, fontScale: Float): Int {
    val paneWidth = MINIMUM_PANE_WIDTH_DP * fontScale.coerceAtLeast(1f)
    val total = widthDp + PANE_DIVIDER_AND_GAPS_DP
    return (total / (paneWidth + PANE_DIVIDER_AND_GAPS_DP)).toInt().coerceIn(1, 3)
}

internal fun visibleDetailPanes(
    preferred: Set<DetailPane>, tab: DetailPane, requested: DetailPane?,
): List<DetailPane> {
    if (preferred.size < 2) return listOf(tab)
    return detailReadingOrder.filter { it in preferred || it == requested }
}

internal fun detailPaneColumns(
    panes: List<DetailPane>, capacity: Int,
): List<List<DetailPane>> = when {
    capacity >= 3 && panes.size == 3 -> panes.map { listOf(it) }
    capacity >= 2 && DetailPane.MAP in panes && DetailPane.TRANSCRIPT in panes ->
        listOf(listOf(DetailPane.MAP), panes.filterNot { it == DetailPane.MAP })
    else -> listOf(panes)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RecordingDetailContent(
    app: IdeaMapApp,
    session: Session,
    sessions: List<Session>,
    tab: Int,
    onTab: (Int) -> Unit,
    enabled: Boolean,
    onTranscribe: () -> Unit,
    onImproveAudio: () -> Unit,
    onModels: () -> Unit,
    canExportTranscript: Boolean,
    onExportTranscript: () -> Unit,
) {
    val host = LocalActivity.current as? ComponentActivity ?: return
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val paneState = rememberSaveableStateHolder()
    var preferredNames by rememberSaveable(session.id) { mutableStateOf(arrayListOf<String>()) }
    val preferred = preferredNames.mapTo(mutableSetOf(), DetailPane::valueOf)
    var requestedPane by rememberSaveable(session.id) { mutableStateOf<String?>(null) }
    var showArrangements by rememberSaveable(session.id) { mutableStateOf(false) }
    var draftNames by rememberSaveable(session.id) { mutableStateOf(arrayListOf<String>()) }
    var showMapDetails by rememberSaveable(session.id) { mutableStateOf(false) }

    var returnToMap by rememberSaveable(session.id) { mutableStateOf(false) }
    var sourceId by rememberSaveable(session.id) { mutableStateOf<String?>(null) }
    var sourceQuote by rememberSaveable(session.id) { mutableStateOf<String?>(null) }
    var sourceTime by rememberSaveable(session.id) { mutableStateOf<Long?>(null) }
    var selectionCount by rememberSaveable(session.id) { mutableIntStateOf(0) }
    val source = sourceId?.let { id -> sourceQuote?.let { MapSource(id, it, sourceTime) } }
    val audioId = rememberSaveable(session.id) { mutableStateOf(session.id) }
    val audioPosition = rememberSaveable(session.id) { mutableLongStateOf(0) }
    val followAudio = rememberSaveable(session.id) { mutableStateOf(false) }
    val transcriptPosition = rememberSaveable(session.id) { mutableLongStateOf(audioPosition.longValue) }
    val audio = remember(session.id) { DetailAudio(audioId, audioPosition, transcriptPosition, followAudio) }
    val recordings by rememberUpdatedState(sessions)
    val canPlay by rememberUpdatedState(enabled)
    var returnPlaying by rememberSaveable(session.id) { mutableStateOf(false) }
    val drafts by app.redactions.drafts.collectAsStateWithLifecycle(initialValue = emptyList())
    val saved = drafts.firstOrNull { it.sessionId == session.id && it.state == "SUCCEEDED" }

    fun follow(match: MapSource?) {
        followAudio.value = false
        sourceId = match?.recordingId
        sourceQuote = match?.quote
        sourceTime = match?.startMs
        selectionCount++
    }
    val followSource by rememberUpdatedState<(MapSource?) -> Unit>(::follow)

    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val configuration = LocalConfiguration.current
        val capacity = detailPaneCapacity(maxWidth.value, LocalDensity.current.fontScale)
        val requested = requestedPane?.let(DetailPane::valueOf)
        val panes = visibleDetailPanes(preferred, DetailPane.entries[tab], requested)
        val columns = detailPaneColumns(panes, capacity)
        val split = panes.size > 1
        val compactAudio = split && columns.size < 3
        val stackedReading = columns.any { DetailPane.MAP in it && DetailPane.TRANSCRIPT in it }
        val splitViewport = remember { BringIntoViewRequester() }
        LaunchedEffect(panes, columns.size) {
            if (split) splitViewport.bringIntoView()
        }

        val focus = LocalFocusManager.current
        var panel by remember(host, session.id) { mutableStateOf<MindMapPanel?>(null) }

        fun clearMapFocus() {
            panel?.releaseEmbeddedFocus()
            focus.clearFocus(force = true)
        }

        BackHandler(returnToMap && !split && tab == DetailPane.AUDIO.ordinal) {
            returnToMap = false
            onTab(DetailPane.MAP.ordinal)
        }

        fun showPane(pane: DetailPane) {
            if (!split && tab == DetailPane.MAP.ordinal && pane != DetailPane.MAP) clearMapFocus()
            if (pane != DetailPane.AUDIO) returnToMap = false
            onTab(pane.ordinal)
            requestedPane = pane.name.takeIf { split && pane !in preferred }
        }

        fun seek(match: MapSource, resume: Boolean = audio.wantsPlayback) {
            followSource(match)
            val recording = recordings.firstOrNull { it.id == match.recordingId }
            val start = match.startMs
            showPane(DetailPane.AUDIO)
            returnToMap = !split
            if (recording == null || start == null) {
                audio.report("Source audio is unavailable for this passage.")
            } else if (canPlay) {
                audio.seekSource(recording, start, resume, followTranscript = resume)
            } else {
                audio.report("Stop recording or local processing before seeking.")
            }
        }
        val jumpToSource by rememberUpdatedState<(MapSource) -> Unit>({ seek(it) })
        var mapReturns by rememberSaveable(session.id) { mutableIntStateOf(0) }
        val fullMap = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            mapReturns++
            val wasPlaying = returnPlaying
            returnPlaying = false
            val data = result.data
            if (result.resultCode == Activity.RESULT_OK && data?.getStringExtra(MindMapActivity.SESSION_ID) == session.id) {
                val id = data.getStringExtra(MindMapActivity.SOURCE_RECORDING_ID)
                val quote = data.getStringExtra(MindMapActivity.SOURCE_QUOTE)
                val offset = data.getLongExtra(MindMapActivity.SOURCE_START_MS, -1L)
                if (id != null && quote != null && offset >= 0) seek(MapSource(id, quote, offset), wasPlaying)
            }
        }
        val openMap by rememberUpdatedState<() -> Unit>({
            returnPlaying = audio.wantsPlayback
            audio.pause()
            fullMap.launch(Intent(host, MindMapActivity::class.java)
                .putExtra(MindMapActivity.SESSION_ID, session.id)
                .putExtra(MindMapActivity.ROUTE_SOURCE_TO_DETAIL, true))
        })

        var mapVisited by rememberSaveable(session.id) { mutableStateOf(false) }
        LaunchedEffect(panes) { if (DetailPane.MAP in panes) mapVisited = true }
        DisposableEffect(host, lifecycle, session.id, saved?.revision, mapVisited) {
            val current = saved?.takeIf { mapVisited }?.let { row ->
                MindMapPanel(
                    host = host, sessionId = session.id, panelKey = row.revision,
                    onOpenFull = { openMap() }, onSource = { jumpToSource(it) },
                    onSelection = { followSource(it) },
                )
            }
            panel = current
            val observer = LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_RESUME -> current?.resume()
                    Lifecycle.Event.ON_PAUSE -> current?.pause()
                    else -> Unit
                }
            }
            lifecycle.addObserver(observer)
            onDispose { lifecycle.removeObserver(observer); current?.close(); panel = null }
        }
        var refreshAfterProcessing by remember(session.id) { mutableStateOf(false) }
        LaunchedEffect(enabled, panel) {
            if (!enabled) refreshAfterProcessing = true
            if (enabled && refreshAfterProcessing) {
                refreshAfterProcessing = false
                panel?.refresh()
            }
        }
        LaunchedEffect(mapReturns) { if (mapReturns > 0) panel?.refresh() }
        DisposableEffect(audio, lifecycle) {
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_STOP) audio.pause()
            }
            lifecycle.addObserver(observer)
            onDispose { lifecycle.removeObserver(observer); audio.close() }
        }
        LaunchedEffect(enabled) { if (!enabled) audio.pause() }
        LaunchedEffect(audio.playing) {
            while (audio.playing) { audio.updatePosition(); delay(200) }
        }

        if (showArrangements) AlertDialog(
            onDismissRequest = { showArrangements = false },
            title = { Text("Split view") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    detailReadingOrder.forEach { pane ->
                        val checked = pane.name in draftNames
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(
                                value = checked, role = Role.Checkbox,
                                onValueChange = { selected ->
                                    draftNames = ArrayList(if (selected) draftNames + pane.name else draftNames - pane.name)
                                },
                            ),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Checkbox(checked = checked, onCheckedChange = null)
                            Text(pane.label)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(enabled = draftNames.isNotEmpty(), onClick = {
                    val mapStays = DetailPane.MAP.name in draftNames
                    val nextSplit = draftNames.size > 1
                    if (DetailPane.MAP in panes && (!mapStays || split != nextSplit)) clearMapFocus()
                    preferredNames = ArrayList(draftNames)
                    requestedPane = null
                    returnToMap = false
                    draftNames.singleOrNull()?.let { onTab(DetailPane.valueOf(it).ordinal) }
                    showArrangements = false
                }) { Text("Apply") }
            },
            dismissButton = { TextButton(onClick = { showArrangements = false }) { Text("Cancel") } },
        )

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(
                onClick = {
                    draftNames = ArrayList((if (preferred.size > 1) preferred else setOf(DetailPane.entries[tab])).map { it.name })
                    showArrangements = true
                },
                modifier = Modifier.align(Alignment.End),
            ) { Text("Split view") }
            if (stackedReading) {
                Text(
                    if (configuration.orientation == Configuration.ORIENTATION_PORTRAIT) "Rotate for side-by-side view"
                    else "Map and transcript are stacked at this width",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (split && requested != null && requested !in preferred) {
                TextButton(onClick = {
                    if (requested == DetailPane.MAP) clearMapFocus()
                    requestedPane = null
                }) { Text("Restore split arrangement") }
            }
            if (!split) {
                PrimaryTabRow(selectedTabIndex = tab) {
                    DetailPane.entries.forEach { pane ->
                        Tab(selected = tab == pane.ordinal, onClick = { showPane(pane) }, text = { Text(pane.label) })
                    }
                }
            }
            val minimumHeight = when {
                stackedReading -> if (compactAudio && DetailPane.AUDIO in panes) 580.dp else 480.dp
                else -> 260.dp
            }
            val height = (configuration.screenHeightDp.dp - if (split) 110.dp else 155.dp)
                .coerceAtLeast(minimumHeight)
            Row(
                Modifier.fillMaxWidth().height(height).bringIntoViewRequester(splitViewport),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                columns.forEachIndexed { index, column ->
                    if (index > 0) VerticalDivider(Modifier.fillMaxHeight())
                    Column(Modifier.weight(1f).fillMaxHeight()) {
                        column.forEachIndexed { row, pane ->
                            key(pane) {
                                if (row > 0) HorizontalDivider(Modifier.padding(vertical = 4.dp))
                                val compact = pane == DetailPane.AUDIO && compactAudio
                                val modifier = if (compact) Modifier.fillMaxWidth() else Modifier.fillMaxWidth().weight(1f)
                                Column(modifier) {
                                    if (split && !compact) Text(
                                        pane.label, style = MaterialTheme.typography.titleMedium,
                                        modifier = Modifier.padding(bottom = 4.dp),
                                    )
                                    paneState.SaveableStateProvider(pane.name) {
                                        when (pane) {
                                            DetailPane.AUDIO -> {
                                                val audioSession = recordings.firstOrNull { it.id == audioId.value } ?: session
                                                val original = { audio.seekSource(session, 0, audio.wantsPlayback) }
                                                if (compact) CompactAudio(
                                                    audioSession, session, audio, enabled, original,
                                                ) else AudioTimeline(
                                                    audioSession, session, audio, enabled,
                                                    onOriginal = original,
                                                    onTranscript = { showPane(DetailPane.TRANSCRIPT) },
                                                    onMap = if (panel != null) ({ showPane(DetailPane.MAP) }) else null,
                                                    onImprove = onImproveAudio,
                                                )
                                            }
                                            DetailPane.TRANSCRIPT -> RecordingTranscript(
                                                app, session, source, selectionCount, enabled, onTranscribe, onModels,
                                                playbackRecording = recordings.firstOrNull { it.id == audioId.value },
                                                playbackPosition = transcriptPosition,
                                                followAudio = followAudio.value,
                                                audioPlaying = audio.wantsPlayback,
                                                onFollowAudio = { followAudio.value = true },
                                                onReturnToOriginal = { followAudio.value = false },
                                                onMap = { showPane(DetailPane.MAP) },
                                                canExportTranscript = canExportTranscript,
                                                onExportTranscript = onExportTranscript,
                                                modifier = Modifier.fillMaxSize(),
                                            )
                                            DetailPane.MAP -> {
                                                val viewer = panel
                                                if (viewer != null && (split || !showMapDetails)) {
                                                    key(viewer) {
                                                        AndroidView(
                                                            factory = {
                                                                (viewer.view.parent as? ViewGroup)?.removeView(viewer.view)
                                                                viewer.view
                                                            },
                                                            modifier = Modifier.fillMaxWidth().weight(1f),
                                                            update = { viewer.showEmbedded(split) },
                                                        )
                                                    }
                                                    if (!split) {
                                                        TextButton(onClick = {
                                                            clearMapFocus()
                                                            showMapDetails = true
                                                        }) { Text("Map details") }
                                                    }
                                                } else {
                                                    if (viewer != null) {
                                                        TextButton(onClick = { showMapDetails = false }) { Text("Back to map view") }
                                                    }
                                                    Column(
                                                        Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                                                        verticalArrangement = Arrangement.spacedBy(12.dp),
                                                    ) {
                                                        CleanupPanel(
                                                            app, session, enabled, onModels, mapOnly = true,
                                                            onReview = { showPane(DetailPane.TRANSCRIPT) },
                                                            onOpenMap = { openMap() },
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CompactAudio(
    recording: Session, base: Session, audio: DetailAudio, enabled: Boolean, onOriginal: () -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (recording.id == base.id) "Audio" else "Source recording · " + recording.displayName(),
                modifier = Modifier.weight(1f), style = MaterialTheme.typography.labelLarge,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            if (recording.id != base.id) {
                TextButton(onClick = onOriginal, enabled = enabled) { Text("Original") }
            }
        }
        PlaybackControls(recording, audio, enabled)
        audio.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
    }
}

@Composable
private fun AudioTimeline(
    recording: Session, base: Session, audio: DetailAudio, enabled: Boolean,
    onOriginal: () -> Unit, onTranscript: () -> Unit, onMap: (() -> Unit)?, onImprove: () -> Unit,
) {

    var linkStatus by remember(base.id) { mutableIntStateOf(0) }
    LaunchedEffect(base.id, enabled, base.rawTranscript) {
        if (enabled && base.transcriptionStatus == TranscriptionStatus.DONE) {
            linkStatus = withContext(Dispatchers.IO) {
                val file = File(base.audioPath)
                val sections = AudioLinks.read(file, base.sampleRate)
                val short = AudioLinks.read(file, base.sampleRate, fine = true)
                when {
                    AudioLinks.complete(file, short) && AudioLinks.sentenceScanComplete(file, sections) -> 3
                    AudioLinks.complete(file, short) -> 2
                    AudioLinks.complete(file, sections) -> 1
                    else -> 0
                }
            }
        }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (recording.id != base.id) {
            Text("Source recording · " + recording.displayName(), style = MaterialTheme.typography.titleMedium)
            TextButton(onClick = onOriginal, enabled = enabled) { Text("Return to original recording") }
        }
        PlaybackControls(recording, audio, enabled)
        audio.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (!enabled) Text("Playback is available after local processing stops.")
        if (recording.id == base.id && base.transcriptionStatus == TranscriptionStatus.DONE) {
            Text(when (linkStatus) {
                3 -> "Local audio links ready."
                2 -> "Short audio links ready."
                1 -> "Section audio links ready."
                else -> "Build local audio links to find passages from map nodes."
            })
            if (linkStatus < 3 && !base.rawTranscript.isNullOrBlank()) OutlinedButton(onClick = onImprove, enabled = enabled && base.durationMs > 0) {
                Text(when (linkStatus) {
                    2 -> "Improve transcript timing locally"
                    1 -> "Improve audio links locally"
                    else -> "Build audio links locally"
                })
            }
        }
        OutlinedButton(onClick = onTranscript) { Text("Review transcript") }
        onMap?.let { TextButton(onClick = it) { Text("Back to map") } }
    }
}

@Composable
private fun PlaybackControls(recording: Session, audio: DetailAudio, enabled: Boolean) {
    val canPlay = enabled && recording.status != RecordingStatus.RECORDING && recording.durationMs > 0
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        FilledIconButton(enabled = canPlay, onClick = { audio.toggle(recording) }) {
            Icon(painterResource(if (audio.wantsPlayback) R.drawable.ic_pause else R.drawable.ic_play),
                contentDescription = if (audio.wantsPlayback) "Pause" else "Play recording")
        }
        Column(Modifier.weight(1f)) {
            val end = recording.durationMs.coerceAtLeast(1)
            Slider(
                value = audio.position.coerceIn(0, end).toFloat(),
                onValueChange = { audio.seekSource(recording, it.toLong(), audio.wantsPlayback) },
                valueRange = 0f..end.toFloat(),
                enabled = canPlay,
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(duration(audio.position), style = MaterialTheme.typography.bodySmall)
                Text(duration(recording.durationMs), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

/** One full recording timeline for every pane in a recording detail. */
private class DetailAudio(
    private val id: MutableState<String>,
    private val cursor: MutableLongState,
    private val transcriptCursor: MutableLongState,
    private val followAudio: MutableState<Boolean>,
) {
    private var player: MediaPlayer? = null
    private var prepared = false
    private var seeking = false
    private var nextSeek: Long? = null
    var wantsPlayback by mutableStateOf(false)
        private set
    var playing by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    val position get() = cursor.longValue

    fun report(message: String) { error = message }

    fun toggle(recording: Session) {
        if (wantsPlayback) pause() else seekSource(recording, position, true)
    }

    fun seekSource(recording: Session, offset: Long, resume: Boolean, followTranscript: Boolean = true) {
        if (recording.durationMs <= 0 || !File(recording.audioPath).isFile) {
            report("The source audio file is missing or unavailable.")
            return
        }
        if (id.value != recording.id) {
            close()
            id.value = recording.id
        }
        error = null
        followAudio.value = followTranscript
        cursor.longValue = offset.coerceIn(0, (recording.durationMs - 1).coerceAtLeast(0))
        transcriptCursor.longValue = cursor.longValue
        wantsPlayback = resume
        if (player == null) {
            if (resume) prepare(recording.audioPath)
        } else if (prepared) {
            withPlayer { requestSeek(it, position) }
        }
    }

    private fun prepare(path: String) {
        val created = MediaPlayer()
        player = created
        withPlayer { current ->
            current.setDataSource(path)
            current.setOnPreparedListener {
                if (player === it) {
                    prepared = true
                    withPlayer { ready -> requestSeek(ready, position) }
                }
            }
            current.setOnSeekCompleteListener {
                if (player === it) {
                    seeking = false
                    val pending = nextSeek
                    nextSeek = null
                    withPlayer { ready ->
                        if (pending != null) requestSeek(ready, pending)
                        else if (wantsPlayback) { ready.start(); playing = true }
                    }
                }
            }
            current.setOnCompletionListener {
                if (player === it) {
                    wantsPlayback = false
                    playing = false
                    cursor.longValue = 0
                }
            }
            current.setOnErrorListener { failed, _, _ ->
                if (player === failed) playbackError()
                true
            }
            current.prepareAsync()
        }
    }

    private fun requestSeek(current: MediaPlayer, offset: Long) {
        if (seeking) {
            nextSeek = offset
            return
        }
        if (playing) current.pause()
        playing = false
        seeking = true
        current.seekTo(offset.coerceAtMost((current.duration.toLong() - 1).coerceAtLeast(0)), MediaPlayer.SEEK_CLOSEST)
    }

    fun updatePosition() {
        if (playing) withPlayer {
            cursor.longValue = it.currentPosition.toLong()
            transcriptCursor.longValue = cursor.longValue
        }
    }

    fun pause() {
        wantsPlayback = false
        if (playing) withPlayer { updatePosition(); it.pause() }
        playing = false
    }

    fun close() {
        wantsPlayback = false
        playing = false
        prepared = false
        seeking = false
        nextSeek = null
        val old = player
        player = null
        old?.release()
    }

    private fun playbackError() {
        close()
        report("Could not play this recording.")
    }

    private inline fun withPlayer(block: (MediaPlayer) -> Unit) {
        val current = player ?: return
        try { block(current) }
        catch (_: Exception) { playbackError() }
    }
}
