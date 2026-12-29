package com.hinz.ideamap.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hinz.ideamap.IdeaMapApp
import com.hinz.ideamap.data.RecordingStatus
import com.hinz.ideamap.data.Session
import com.hinz.ideamap.data.TranscriptionStatus
import com.hinz.ideamap.gemini.SourceQuote
import com.hinz.ideamap.merge.displayName
import com.hinz.ideamap.redaction.SelectedTranscript
import com.hinz.ideamap.render.MapSource
import com.hinz.ideamap.stt.AudioLinks
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private data class TranscriptParagraph(val range: IntRange, val startMs: Long?)

private data class TranscriptReading(
    val recording: Session,
    val text: String,
    val paragraphs: List<TranscriptParagraph>,
    val reviewed: Boolean = false,
    val highlight: IntRange? = null,
    val sourceTime: Long? = null,
    val timing: TranscriptPlaybackTiming? = null,
) {
    val sourceRow get() = highlight?.let { range ->
        paragraphs.indexOfFirst { range.first <= it.range.last && range.last >= it.range.first }
            .takeIf { it >= 0 }
            ?.plus(1) // Header is the first list item.
    }
}

@Composable
internal fun RecordingTranscript(
    app: IdeaMapApp,
    session: Session,
    source: MapSource?,
    selectionCount: Int,
    enabled: Boolean,
    onTranscribe: () -> Unit,
    onModels: () -> Unit,
    playbackRecording: Session?,
    playbackPosition: LongState,
    followAudio: Boolean,
    audioPlaying: Boolean,
    onFollowAudio: () -> Unit,
    onReturnToOriginal: () -> Unit,
    onMap: () -> Unit,
    canExportTranscript: Boolean,
    onExportTranscript: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var reading by remember(session.id) { mutableStateOf<TranscriptReading?>(null) }
    var noPassage by remember(session.id) { mutableStateOf(false) }
    var lastFollowed by rememberSaveable(session.id) { mutableIntStateOf(-1) }
    var advancedRequests by rememberSaveable(session.id) { mutableIntStateOf(0) }
    var dismissedSelection by rememberSaveable(session.id) { mutableIntStateOf(-1) }
    val readingOriginal = dismissedSelection == selectionCount
    val currentlyFollowingAudio by rememberUpdatedState(followAudio)
    var autoScrollPaused by rememberSaveable(session.id) { mutableStateOf(false) }
    var playbackReading by remember(playbackRecording?.id, followAudio) { mutableStateOf<TranscriptReading?>(null) }
    LaunchedEffect(playbackRecording, followAudio, enabled) {
        if (followAudio) {
            playbackReading = playbackRecording?.let { recording ->
                withContext(Dispatchers.IO) {
                    transcriptReading(recording, recording.rawTranscript.orEmpty(), forPlayback = true)
                }
            }
        }
    }

    LaunchedEffect(session, source, selectionCount, enabled, readingOriginal) {
        if (readingOriginal) {
            noPassage = false
            reading = withContext(Dispatchers.IO) { transcriptReading(session, session.rawTranscript.orEmpty()) }
        } else if (source == null) {
            noPassage = selectionCount > 0
            val previous = reading
            reading = if (previous != null && noPassage) {
                previous.copy(highlight = null, sourceTime = null)
            } else {
                withContext(Dispatchers.IO) { transcriptReading(session, session.rawTranscript.orEmpty()) }
            }
        } else {
            val verified = withContext(Dispatchers.IO) {
                val recording = if (source.recordingId == session.id) session else app.repository.get(source.recordingId)
                recording?.let { openSource(app, it, source) }
            }
            noPassage = verified == null
            if (verified == null) {
                val previous = reading
                reading = previous?.copy(highlight = null, sourceTime = null)
                    ?: withContext(Dispatchers.IO) { transcriptReading(session, session.rawTranscript.orEmpty()) }
            } else {
                reading = verified
                if (!currentlyFollowingAudio && lastFollowed != selectionCount) {
                    verified.sourceRow?.let { list.requestScrollToItem(it) }
                    lastFollowed = selectionCount
                }
            }
        }
    }

    val playingText = playbackReading.takeIf { followAudio }
    val shown = playingText ?: reading
    if (shown == null) {
        Box(modifier, contentAlignment = Alignment.Center) { Text("Opening transcript…") }
        return
    }
    val recording = shown.recording
    val canReview = session.transcriptionStatus == TranscriptionStatus.DONE && !session.rawTranscript.isNullOrBlank()
    val cleanupResults by remember(app) { app.cleanup.observe() }.collectAsStateWithLifecycle(initialValue = emptyList())
    val cleanupResult = cleanupResults.firstOrNull { it.sessionId == session.id }
    val hasSelection = runCatching { SelectedTranscript.text(session.rawTranscript, cleanupResult) }.isSuccess
    val sameRecording = recording.id == session.id
    val showReviewShortcuts = canReview && sameRecording && !hasSelection
    val activePassage by remember(playingText?.timing, playbackPosition) {
        derivedStateOf { playingText?.timing?.passageAt(playbackPosition.longValue) }
    }
    val playingRow = activePassage?.textRange?.let { range ->
        shown.paragraphs.indexOfFirst { it.range.last >= range.first && it.range.first <= range.last }
            .takeIf { it >= 0 }?.plus(1)
    }
    val canFollowAudio = playingText?.timing != null
    val showResume = (canFollowAudio && autoScrollPaused) ||
        (audioPlaying && !followAudio && playbackRecording?.rawTranscript?.isNotBlank() == true)
    val showMissingSource = noPassage && playingText == null
    val trackingScroll by rememberUpdatedState(canFollowAudio)
    val scrollObserver = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (trackingScroll && source == NestedScrollSource.UserInput && available.y != 0f) {
                    autoScrollPaused = true
                }
                return Offset.Zero
            }
        }
    }
    LaunchedEffect(playingText?.recording?.id, playingRow, autoScrollPaused) {
        if (!autoScrollPaused && playingRow != null) list.requestScrollToItem(playingRow)
    }
    val cleanupRow = 1 + shown.paragraphs.size
    val sourceRow = shown.sourceRow
    val accent = MaterialTheme.colorScheme.primary
    val highlightColor = MaterialTheme.colorScheme.primaryContainer
    val muted = MaterialTheme.colorScheme.onSurfaceVariant

    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (showReviewShortcuts || showMissingSource || !sameRecording || showResume) {
            Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, shape = MaterialTheme.shapes.medium) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
                    if (!sameRecording) {
                        Text(
                            "Source recording · " + recording.displayName(),
                            Modifier.padding(8.dp),
                            style = MaterialTheme.typography.titleSmall,
                        )
                    }
                    if (!sameRecording) {
                        TextButton(onClick = {
                            onReturnToOriginal()
                            dismissedSelection = selectionCount
                            list.requestScrollToItem(0)
                        }) { Text("Return to original transcript") }
                    }
                    if (showReviewShortcuts) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            TextButton(
                                enabled = enabled,
                                onClick = { scope.launch { list.animateScrollToItem(cleanupRow) } },
                                modifier = Modifier.weight(1f),
                            ) { Text("Review repetitions") }
                            TextButton(
                                enabled = enabled,
                                onClick = {
                                    advancedRequests++
                                    scope.launch { list.animateScrollToItem(cleanupRow) }
                                },
                                modifier = Modifier.weight(1f),
                            ) { Text("Clean up") }
                        }
                    }
                    if (showResume) {
                        TextButton(onClick = {
                            autoScrollPaused = false
                            onFollowAudio()
                        }) { Text("Resume following audio") }
                    }
                    if (showMissingSource) {
                        Text(
                            "No verified source passage for this node.",
                            Modifier.padding(8.dp),
                            color = muted,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        }
        SelectionContainer(Modifier.weight(1f)) {
            LazyColumn(
                modifier = Modifier.nestedScroll(scrollObserver),
                state = list,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(key = "transcript-header") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = onExportTranscript,
                            enabled = canExportTranscript && sameRecording,
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("Export transcript to Obsidian") }
                        val complete = recording.transcriptionStatus == TranscriptionStatus.DONE
                        if (!complete && sameRecording) {
                            Text(
                                when {
                                    recording.transcriptionStatus == TranscriptionStatus.RUNNING -> "Transcribing on this phone"
                                    recording.status == RecordingStatus.RECORDING -> "Recording in progress"
                                    recording.durationMs <= 0 -> "No audio available"
                                    else -> "Transcribe on this phone"
                                },
                                style = MaterialTheme.typography.titleMedium,
                            )
                            if (recording.status != RecordingStatus.RECORDING && recording.durationMs > 0 &&
                                recording.transcriptionStatus != TranscriptionStatus.RUNNING
                            ) {
                                Button(onClick = onTranscribe, enabled = enabled) {
                                    Text(when {
                                        recording.transcribedFrames > 0 -> "Resume transcription"
                                        recording.transcriptionStatus == TranscriptionStatus.NOT_STARTED -> "Transcribe"
                                        else -> "Retry transcription"
                                    })
                                }
                            }
                        }
                        recording.transcriptionError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                        if (shown.text.isNotBlank()) {
                            Text(
                                when {
                                    shown.reviewed -> "Reviewed source transcript"
                                    complete -> "Original transcript"
                                    else -> "Saved partial transcript"
                                },
                                style = MaterialTheme.typography.titleMedium,
                            )
                        } else if (complete) {
                            Text("No speech was recognized.", style = MaterialTheme.typography.bodyLarge)
                        }
                        if (playingText != null && !canFollowAudio && shown.text.isNotBlank()) {
                            Text("Audio timing is unavailable for this transcript.", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                if (shown.paragraphs.isNotEmpty()) {
                    itemsIndexed(shown.paragraphs) { index, paragraph ->
                        val text = shown.text
                        val sourceRange = activePassage?.textRange ?: shown.highlight
                        val marked = sourceRange != null && sourceRange.first <= paragraph.range.last &&
                            sourceRange.last >= paragraph.range.first
                        val paragraphText = remember(text, paragraph, sourceRange, highlightColor) {
                            buildAnnotatedString {
                                val start = paragraph.range.first
                                val end = paragraph.range.last + 1
                                if (marked) {
                                    val from = maxOf(start, sourceRange.first)
                                    val until = minOf(end, sourceRange.last + 1)
                                    append(text.substring(start, from))
                                    withStyle(SpanStyle(background = highlightColor)) {
                                        append(text.substring(from, until))
                                    }
                                    append(text.substring(until, end))
                                } else {
                                    append(text.substring(start, end))
                                }
                            }
                        }
                        val audioMarker = if (marked && activePassage != null) {
                            Modifier.semantics {
                                stateDescription = if (activePassage?.isSentence == true) "Current audio sentence" else "Current audio passage"
                            }
                        } else Modifier
                        Row(Modifier.fillMaxWidth().then(audioMarker), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            val sourceTimestamp = shown.sourceTime.takeIf { marked && sourceRow == index + 1 }
                            val timestamp = sourceTimestamp ?: paragraph.startMs
                            Text(
                                timestamp?.let(::duration).orEmpty(),
                                Modifier.width(52.dp).padding(top = 3.dp),
                                style = MaterialTheme.typography.labelMedium,
                                color = if (marked) accent else muted,
                            )
                            Text(
                                paragraphText,
                                modifier = Modifier.weight(1f)
                                    .drawBehind {
                                        if (marked) drawLine(accent, Offset.Zero, Offset(0f, size.height), 2.dp.toPx())
                                    }
                                    .padding(start = 8.dp),
                                style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 26.sp),
                            )
                        }
                    }
                }
                if (sameRecording) item(key = "transcript-review") {
                    CleanupPanel(
                        app,
                        session,
                        canStart = enabled,
                        onModels = onModels,
                        onMap = onMap,
                        openAdvanced = advancedRequests,
                    )
                }
            }
        }
    }
}

private suspend fun openSource(app: IdeaMapApp, recording: Session, source: MapSource): TranscriptReading? {
    val original = recording.rawTranscript.orEmpty()
    val originalRange = SourceQuote.uniqueRange(original, source.quote)
    if (originalRange != null) {
        return transcriptReading(recording, original, highlight = originalRange, sourceTime = source.startMs)
    }
    val reviewed = app.redactions.dao.get(recording.id)?.source.orEmpty()
    val reviewedRange = SourceQuote.uniqueRange(reviewed, source.quote) ?: return null
    return transcriptReading(recording, reviewed, reviewed = true, highlight = reviewedRange, sourceTime = source.startMs)
}

private fun transcriptReading(
    recording: Session,
    text: String,
    reviewed: Boolean = false,
    highlight: IntRange? = null,
    sourceTime: Long? = null,
    forPlayback: Boolean = false,
): TranscriptReading {
    val file = File(recording.audioPath)
    val sections = AudioLinks.read(file, recording.sampleRate)
    val spokenSections = sections.filter { it.text.isNotBlank() }
    val timing = if (forPlayback) {
        transcriptPlaybackTiming(
            text, sections, recording.sampleRate,
            fineSections = AudioLinks.read(file, recording.sampleRate, fine = true),
        )
    } else null
    // Section offsets are exact when the transcript is the original checkpoint concatenation.
    // A rebuilt index can contain different wording, so it must not label unverified paragraph times.
    val starts = timing?.startTimesMs ?: if (spokenSections.isNotEmpty() && spokenSections.joinToString("\n\n") { it.text } == text) {
        var offset = 0
        spokenSections.associate { section ->
            val start = offset
            offset += section.text.length + 2
            start to section.start * 1000 / recording.sampleRate
        }
    } else emptyMap()
    val separators = Regex("""\n[ \t]*\n+""").findAll(text).map { it.range.last + 1 }
    val boundaries = (sequenceOf(0, text.length) + separators + starts.keys.asSequence()).distinct().sorted().toList()
    val paragraphs = buildList {
        for ((start, end) in boundaries.zipWithNext()) {
            var cursor = start
            while (cursor < end) {
                val last = if (end - cursor <= 440) end else {
                    text.lastIndexOf(' ', cursor + 440).takeIf { it > cursor } ?: (cursor + 440)
                }
                val content = text.substring(cursor, last)
                val firstNonSpace = content.indexOfFirst { !it.isWhitespace() }
                val lastNonSpace = content.indexOfLast { !it.isWhitespace() }
                if (firstNonSpace >= 0) {
                    add(TranscriptParagraph((cursor + firstNonSpace)..(cursor + lastNonSpace), starts[cursor]))
                }
                cursor = last
            }
        }
    }
    return TranscriptReading(recording, text, paragraphs, reviewed, highlight, sourceTime, timing)
}
