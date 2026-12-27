package com.hinz.ideamap.ui

import android.app.Activity
import android.content.Intent
import android.media.MediaPlayer
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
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

internal enum class DetailArrangement(val label: String, val panes: List<DetailPane>) {
    TABS("Single pane", emptyList()),
    MAP_TRANSCRIPT("Map + Transcript", listOf(DetailPane.MAP, DetailPane.TRANSCRIPT)),
    MAP_AUDIO("Map + Audio", listOf(DetailPane.MAP, DetailPane.AUDIO)),
    AUDIO_TRANSCRIPT("Audio + Transcript", listOf(DetailPane.AUDIO, DetailPane.TRANSCRIPT)),
    ALL("Map + Transcript + Audio", listOf(DetailPane.MAP, DetailPane.TRANSCRIPT, DetailPane.AUDIO)),
}

private const val MINIMUM_PANE_WIDTH_DP = 292f
private const val PANE_DIVIDER_AND_GAPS_DP = 17f

internal fun detailPaneCapacity(widthDp: Float, fontScale: Float): Int {
    val paneWidth = MINIMUM_PANE_WIDTH_DP * fontScale.coerceAtLeast(1f)
    val total = widthDp + PANE_DIVIDER_AND_GAPS_DP
    return (total / (paneWidth + PANE_DIVIDER_AND_GAPS_DP)).toInt().coerceIn(1, 3)
}

internal fun DetailArrangement.fittedPanes(capacity: Int): List<DetailPane> = when {
    capacity < 2 -> emptyList()
    this == DetailArrangement.ALL && capacity == 2 -> DetailArrangement.MAP_TRANSCRIPT.panes
    else -> panes
}

internal fun visibleDetailPanes(
    fitted: List<DetailPane>, capacity: Int, tab: DetailPane, requested: DetailPane?,
): List<DetailPane> = when {
    fitted.isEmpty() -> listOf(tab)
    requested == null || requested in fitted -> fitted
    capacity == 3 -> DetailArrangement.ALL.panes
    requested == DetailPane.AUDIO -> DetailArrangement.MAP_AUDIO.panes
    else -> DetailArrangement.MAP_TRANSCRIPT.panes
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
) {
    val host = LocalActivity.current as? ComponentActivity ?: return
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val paneState = rememberSaveableStateHolder()
    var arrangement by rememberSaveable(session.id) { mutableStateOf(DetailArrangement.TABS.name) }
    var requestedPane by rememberSaveable(session.id) { mutableStateOf<String?>(null) }
    var showArrangements by remember { mutableStateOf(false) }
    var showMapDetails by rememberSaveable(session.id) { mutableStateOf(false) }
    var transcriptBelowMap by rememberSaveable(session.id) { mutableStateOf(false) }
    var returnToMap by rememberSaveable(session.id) { mutableStateOf(false) }
    var sourceId by rememberSaveable(session.id) { mutableStateOf<String?>(null) }
    var sourceQuote by rememberSaveable(session.id) { mutableStateOf<String?>(null) }
    var sourceTime by rememberSaveable(session.id) { mutableStateOf<Long?>(null) }
    var selectionCount by rememberSaveable(session.id) { mutableIntStateOf(0) }
    val source = sourceId?.let { id -> sourceQuote?.let { MapSource(id, it, sourceTime) } }
    val audioId = rememberSaveable(session.id) { mutableStateOf(session.id) }
    val audioPosition = rememberSaveable(session.id) { mutableLongStateOf(0) }
    val audio = remember(session.id) { DetailAudio(audioId, audioPosition) }
    val recordings by rememberUpdatedState(sessions)
    val canPlay by rememberUpdatedState(enabled)
    var returnPlaying by rememberSaveable(session.id) { mutableStateOf(false) }
    val drafts by app.redactions.drafts.collectAsStateWithLifecycle(initialValue = emptyList())
    val saved = drafts.firstOrNull { it.sessionId == session.id && it.state == "SUCCEEDED" }

    fun follow(match: MapSource?) {
        sourceId = match?.recordingId
        sourceQuote = match?.quote
        sourceTime = match?.startMs
        selectionCount++
    }
    val followSource by rememberUpdatedState<(MapSource?) -> Unit>(::follow)

    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val capacity = detailPaneCapacity(maxWidth.value, LocalDensity.current.fontScale)
        val chosen = DetailArrangement.valueOf(arrangement)
        val fitted = chosen.fittedPanes(capacity)
        val requested = requestedPane?.let(DetailPane::valueOf)
        val panes = visibleDetailPanes(fitted, capacity, DetailPane.entries[tab], requested)
        val split = panes.size > 1
        val canStackTranscript = !split && tab == DetailPane.MAP.ordinal &&
            chosen in listOf(DetailArrangement.MAP_TRANSCRIPT, DetailArrangement.ALL)

        BackHandler(returnToMap && !split && tab == DetailPane.AUDIO.ordinal) {
            returnToMap = false
            onTab(DetailPane.MAP.ordinal)
        }

        fun showPane(pane: DetailPane) {
            if (pane != DetailPane.AUDIO) returnToMap = false
            onTab(pane.ordinal)
            requestedPane = pane.name.takeIf { split && pane !in fitted }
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
                audio.seekSource(recording, start, resume)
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
        var panel by remember(host, session.id) { mutableStateOf<MindMapPanel?>(null) }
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

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.align(Alignment.End)) {
                TextButton(onClick = { showArrangements = true }) {
                    Text(if (chosen == DetailArrangement.TABS) "Split view" else "Split view · " + chosen.label)
                }
                DropdownMenu(expanded = showArrangements, onDismissRequest = { showArrangements = false }) {
                    for (choice in DetailArrangement.entries) {
                        DropdownMenuItem(text = { Text(choice.label) }, onClick = {
                            arrangement = choice.name
                            requestedPane = null
                            showArrangements = false
                        })
                    }
                }
            }
            if (split && requested != null && panes != fitted) {
                TextButton(onClick = { requestedPane = null }) { Text("Restore split arrangement") }
            }
            if (!split) {
                PrimaryTabRow(selectedTabIndex = tab) {
                    DetailPane.entries.forEach { pane ->
                        Tab(selected = tab == pane.ordinal, onClick = { onTab(pane.ordinal) }, text = { Text(pane.label) })
                    }
                }
            }
            val minimumHeight = if (canStackTranscript && transcriptBelowMap && !showMapDetails) 500.dp else 240.dp
            val height = (LocalConfiguration.current.screenHeightDp.dp - if (split) 120.dp else 155.dp)
                .coerceAtLeast(minimumHeight)
            Row(Modifier.fillMaxWidth().height(height), horizontalArrangement = Arrangement.spacedBy(if (split) 8.dp else 0.dp)) {
                panes.forEachIndexed { index, pane ->
                    key(pane) {
                        if (index > 0) VerticalDivider(Modifier.fillMaxHeight())
                        Column(Modifier.weight(1f).fillMaxHeight()) {
                            if (split) Text(pane.label, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(bottom = 8.dp))
                            paneState.SaveableStateProvider(pane.name) {
                                when (pane) {
                                    DetailPane.AUDIO -> {
                                        val audioSession = sessions.firstOrNull { it.id == audioId.value } ?: session
                                        AudioTimeline(
                                            audioSession, session, audio, enabled,
                                            onOriginal = { audio.seekSource(session, 0, audio.wantsPlayback) },
                                            onTranscript = { showPane(DetailPane.TRANSCRIPT) },
                                            onMap = if (panel != null) ({ showPane(DetailPane.MAP) }) else null,
                                            onImprove = onImproveAudio,
                                        )
                                    }
                                    DetailPane.TRANSCRIPT -> RecordingTranscript(
                                        app, session, source, selectionCount, enabled, onTranscribe, onModels,
                                        onMap = { showPane(DetailPane.MAP) },
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                    DetailPane.MAP -> {
                                        val viewer = panel
                                        if (viewer != null && !showMapDetails) {
                                            key(viewer) {
                                                AndroidView(
                                                    factory = {
                                                        (viewer.view.parent as? ViewGroup)?.removeView(viewer.view)
                                                        viewer.view
                                                    },
                                                    modifier = Modifier.fillMaxWidth().weight(1f),
                                                )
                                            }
                                            TextButton(onClick = { showMapDetails = true }) { Text("Map details") }
                                            if (canStackTranscript) {
                                                TextButton(onClick = { transcriptBelowMap = !transcriptBelowMap }) {
                                                    Text(if (transcriptBelowMap) "Hide transcript below map" else "Show transcript below map")
                                                }
                                                if (transcriptBelowMap) {
                                                    HorizontalDivider()
                                                    paneState.SaveableStateProvider(DetailPane.TRANSCRIPT.name) {
                                                        RecordingTranscript(
                                                            app, session, source, selectionCount, enabled, onTranscribe, onModels,
                                                            onMap = { showPane(DetailPane.MAP) },
                                                            modifier = Modifier.weight(1f).fillMaxWidth(),
                                                        )
                                                    }
                                                }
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

@Composable
private fun AudioTimeline(
    recording: Session, base: Session, audio: DetailAudio, enabled: Boolean,
    onOriginal: () -> Unit, onTranscript: () -> Unit, onMap: (() -> Unit)?, onImprove: () -> Unit,
) {
    val canPlay = enabled && recording.status != RecordingStatus.RECORDING && recording.durationMs > 0
    var linkStatus by remember(base.id) { mutableIntStateOf(0) }
    LaunchedEffect(base.id, enabled, base.rawTranscript) {
        if (enabled && base.transcriptionStatus == TranscriptionStatus.DONE) {
            linkStatus = withContext(Dispatchers.IO) {
                val file = File(base.audioPath)
                when {
                    AudioLinks.complete(file, AudioLinks.read(file, base.sampleRate, fine = true)) -> 2
                    AudioLinks.complete(file, AudioLinks.read(file, base.sampleRate)) -> 1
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
        audio.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (!enabled) Text("Playback is available after local processing stops.")
        if (recording.id == base.id && base.transcriptionStatus == TranscriptionStatus.DONE) {
            Text(when (linkStatus) {
                2 -> "Short audio links ready."
                1 -> "Section audio links ready."
                else -> "Build local audio links to find passages from map nodes."
            })
            if (linkStatus < 2) OutlinedButton(onClick = onImprove, enabled = enabled && base.durationMs > 0) {
                Text(if (linkStatus == 1) "Improve audio links locally" else "Build audio links locally")
            }
        }
        OutlinedButton(onClick = onTranscript) { Text("Review transcript") }
        onMap?.let { TextButton(onClick = it) { Text("Back to map") } }
    }
}

/** One full recording timeline for every pane in a recording detail. */
private class DetailAudio(private val id: MutableState<String>, private val cursor: MutableLongState) {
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

    fun seekSource(recording: Session, offset: Long, resume: Boolean) {
        if (recording.durationMs <= 0 || !File(recording.audioPath).isFile) {
            report("The source audio file is missing or unavailable.")
            return
        }
        if (id.value != recording.id) {
            close()
            id.value = recording.id
        }
        error = null
        cursor.longValue = offset.coerceIn(0, (recording.durationMs - 1).coerceAtLeast(0))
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
        if (playing) withPlayer { cursor.longValue = it.currentPosition.toLong() }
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
