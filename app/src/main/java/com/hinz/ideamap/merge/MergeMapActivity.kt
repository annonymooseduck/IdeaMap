package com.hinz.ideamap.merge

import android.app.Application
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.hinz.ideamap.IdeaMapApp
import com.hinz.ideamap.audio.CaptureBus
import com.hinz.ideamap.audio.CapturePhase
import com.hinz.ideamap.cleanup.CleanupBus
import com.hinz.ideamap.cleanup.CleanupController
import com.hinz.ideamap.data.Session
import com.hinz.ideamap.gemini.GeminiFailure
import com.hinz.ideamap.models.DownloadBus
import com.hinz.ideamap.models.ModelCatalog
import com.hinz.ideamap.redaction.SelectedTranscript
import com.hinz.ideamap.stt.TranscriptionBus
import com.hinz.ideamap.ui.colors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.text.DateFormat
import java.util.Date

class MergeMapActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        val app = application as IdeaMapApp
        val id = intent.getStringExtra(TARGET) ?: return finish()
        val state = ViewModelProvider(this)[MergeMapModel::class.java]
        state.load(id)
        setContent {
            MaterialTheme(colorScheme = colors) {
                Surface {
                    MergeMapScreen(app, state, { finish() }) {
                        setResult(RESULT_OK)
                        finish()
                    }
                }
            }
        }
    }

    companion object { const val TARGET = "targetRecording" }
}

internal class MergeMapModel(application: Application) : AndroidViewModel(application) {
    private val app = application as IdeaMapApp
    var target by mutableStateOf<MergeTarget?>(null); private set
    var sourceId by mutableStateOf<String?>(null); private set
    var review by mutableStateOf<MergeReview?>(null); private set
    var proposal by mutableStateOf<List<MergeChange>?>(null); private set
    var message by mutableStateOf<String?>(null); private set
    var busy by mutableStateOf(false); private set

    fun load(id: String) {
        if (target != null || busy) return
        run {
            app.ready.await()
            target = app.merges.target(id)
        }
    }

    fun select(id: String) {
        sourceId = id
        message = null
    }

    fun prepare() = run {
        review = app.merges.prepare(checkNotNull(target), checkNotNull(sourceId))
    }

    fun hide(phrase: String) {
        val current = review ?: return
        try {
            review = current.copy(payload = current.payload.hide(phrase.trim()))
            message = null
        } catch (e: IllegalArgumentException) {
            message = e.message ?: "Enter a phrase visible in the preview."
        }
    }

    fun send() = run { proposal = app.merges.propose(checkNotNull(review)) }

    fun apply(changes: List<MergeChange>, done: () -> Unit) = run {
        app.merges.apply(checkNotNull(review), changes)
        done()
    }

    fun back() {
        when {
            proposal != null -> proposal = null
            review != null -> review = null
            else -> sourceId = null
        }
        message = null
    }

    private fun run(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        message = null
        viewModelScope.launch {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message = when (e) {
                    is GeminiFailure, is IllegalStateException, is IllegalArgumentException -> e.message
                    else -> "Could not complete this step. The saved map is kept."
                }
            } finally {
                busy = false
            }
        }
    }
}

@Composable
private fun MergeMapScreen(app: IdeaMapApp, state: MergeMapModel, close: () -> Unit, done: () -> Unit) {
    val sessions by app.repository.sessions.collectAsStateWithLifecycle(initialValue = emptyList())
    val cleanups by app.cleanup.observe().collectAsStateWithLifecycle(initialValue = emptyList())
    val drafts by app.redactions.drafts.collectAsStateWithLifecycle(initialValue = emptyList())
    val local by CleanupBus.state.collectAsStateWithLifecycle()
    val capture by CaptureBus.state.collectAsStateWithLifecycle()
    val transcription by TranscriptionBus.state.collectAsStateWithLifecycle()
    val download by DownloadBus.state.collectAsStateWithLifecycle()
    val canScan = !local.busy && !transcription.busy && !download.busy && capture.phase == CapturePhase.IDLE
    val target = state.target
    val selected = sessions.firstOrNull { it.id == state.sourceId }
    val review = state.review
    val proposal = state.proposal
    val back = {
        if (!state.busy) {
            if (state.sourceId == null) close() else state.back()
        }
    }
    BackHandler(onBack = back)
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 20.dp, vertical = 10.dp)) {
        TextButton(onClick = back, enabled = !state.busy) { Text("← Back") }
        val heading = when {
            proposal != null -> "Review map changes"
            review != null -> "Review what goes to Google"
            selected != null -> selected.displayName()
            else -> "Add recording"
        }
        Text(heading, style = MaterialTheme.typography.headlineSmall)
        if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))
        state.message?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 8.dp)) }
        key(heading) {
            Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when {
                    proposal != null && review != null -> Proposal(review, proposal, state.busy, done, state)
                    review != null -> OutgoingPreview(review, state)
                    selected != null -> {
                        val cleanup = cleanups.firstOrNull { it.sessionId == selected.id }
                        val transcript = runCatching { SelectedTranscript.text(selected.rawTranscript, cleanup) }.getOrNull()
                        val draft = drafts.firstOrNull { it.sessionId == selected.id }
                        val model = ModelCatalog.privacyModel(app.getSharedPreferences("local-models", 0)
                            .getString(ModelCatalog.privacyPreference, null))
                        when {
                            transcript == null -> Text("Open this recording’s Transcript tab and save the text you want to use.")
                            draft?.source == transcript && draft.state in listOf("PREVIEW", "SUCCEEDED") -> {
                                Text("This recording has a privacy scan for the saved transcript.")
                                Button(onClick = { state.prepare() }, enabled = !state.busy) { Text("Prepare merge preview") }
                            }
                            draft?.state in listOf("QUEUED", "SENDING") ->
                                Text("This recording has a map request in progress. Try again when it finishes.")
                            draft?.attemptedAt != null ->
                                Text("Open this recording’s Map tab to review its earlier request. Rebuild its privacy preview there before merging.")
                            else -> {
                                Text("Scan the transcript for names on this phone before preparing the merge.")
                                draft?.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                                if (!local.busy && local.id == null && draft?.error == null)
                                    local.message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                                if (local.id == selected.id && local.busy) Text("Privacy scan in progress…")
                                else if (!app.models.ready(model)) Text("Install the selected privacy model in IdeaMap’s Local models settings.")
                                else Button(onClick = { CleanupController(app).start(selected.id, model.id, redaction = true) },
                                    enabled = canScan && !state.busy) { Text("Scan for private details") }
                            }
                        }
                    }
                    target != null -> {
                        val candidates = sessions.filter { it.id != target.id && it.id !in target.sourceIds && !it.rawTranscript.isNullOrBlank() }
                        if (candidates.isEmpty()) Text("Record and transcribe another note before adding it to this map.")
                        else {
                            Text("Choose one recording to add to this map.")
                            candidates.forEach { session ->
                                OutlinedButton(onClick = { state.select(session.id) }, modifier = Modifier.fillMaxWidth()) {
                                    Text(session.displayName())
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
private fun OutgoingPreview(review: MergeReview, state: MergeMapModel) {
    var approved by remember(review) { mutableStateOf(false) }
    var phrase by rememberSaveable(review.sourceId) { mutableStateOf("") }
    Text("Gemini model · " + review.model)
    Text("The request includes these two sections, fixed merge instructions, and a response schema. Review both for private details.")
    Text("Existing map context", style = MaterialTheme.typography.titleMedium)
    SelectionContainer { Text(review.payload.context) }
    Text("New recording", style = MaterialTheme.typography.titleMedium)
    SelectionContainer { Text(review.payload.note) }
    OutlinedTextField(value = phrase, onValueChange = { phrase = it.take(500); approved = false },
        label = { Text("Additional phrase to hide") }, modifier = Modifier.fillMaxWidth(), enabled = !state.busy)
    OutlinedButton(onClick = {
        state.hide(phrase)
        phrase = ""
    }, enabled = !state.busy && phrase.isNotBlank()) { Text("Hide in preview") }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = approved, onCheckedChange = { approved = it }, enabled = !state.busy)
        Text("I reviewed both sections and approve sending this text to Google.")
    }
    Button(onClick = { approved = false; state.send() }, enabled = approved && !state.busy && phrase.isBlank()) {
        Text("Send for merge proposal")
    }
}

@Composable
private fun Proposal(review: MergeReview, changes: List<MergeChange>, busy: Boolean, done: () -> Unit, state: MergeMapModel) {
    if (changes.isEmpty()) {
        Text("Gemini found no changes to propose for this recording.")
        return
    }
    val selected = remember(changes) {
        mutableStateListOf<Boolean>().apply { addAll(changes.map { it.kind !in setOf(ChangeKind.RESOLVE, ChangeKind.CONFLICT) }) }
    }
    val map = remember(review) { JSONObject(review.target.map.json) }
    val labels = remember(map) { map.getJSONArray("nodes").objects().associate { it.getString("id") to it.getString("label") } }
    Text("Choose the changes to save. You can undo the merge from the map’s More menu.")
    changes.forEachIndexed { index, change ->
        val subject = if (change.kind == ChangeKind.RESOLVE)
            map.getJSONArray("gaps").getJSONObject(change.target.toInt()).getString("question")
        else labels[change.target].orEmpty()
        OutlinedCard(Modifier.fillMaxWidth()) {
            Row(Modifier.padding(vertical = 8.dp)) {
                Checkbox(checked = selected[index], onCheckedChange = { selected[index] = it }, enabled = !busy)
                Column(Modifier.weight(1f).padding(end = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(change.kind.label, style = MaterialTheme.typography.titleMedium)
                    Text(subject, style = MaterialTheme.typography.labelLarge)
                    if (change.kind == ChangeKind.ADD) Text(change.label, style = MaterialTheme.typography.titleSmall)
                    if (change.kind in setOf(ChangeKind.ADD, ChangeKind.UPDATE, ChangeKind.CONFLICT) && change.detail.isNotBlank()) Text(change.detail)
                    Text("Source · " + change.quote, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
    Button(onClick = { state.apply(changes.filterIndexed { i, _ -> selected[i] }, done) },
        enabled = !busy && selected.any { it }) { Text("Apply selected changes") }
}

internal fun Session.displayName(): String = name ?: DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(createdAt))
