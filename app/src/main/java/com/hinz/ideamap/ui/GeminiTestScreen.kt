package com.hinz.ideamap.ui

import androidx.activity.compose.LocalActivity
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController

import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hinz.ideamap.IdeaMapApp
import com.hinz.ideamap.render.MindMapActivity
import android.content.Intent
import androidx.compose.ui.platform.LocalContext
import com.hinz.ideamap.audio.CaptureBus
import com.hinz.ideamap.audio.CapturePhase
import com.hinz.ideamap.stt.TranscriptionBus
import com.hinz.ideamap.gemini.*
import kotlinx.coroutines.*

@Composable
fun GeminiTestScreen(app: IdeaMapApp, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val tests by app.syntheticRepository.tests.collectAsStateWithLifecycle(initialValue = emptyList())
    val request by app.geminiController.state.collectAsStateWithLifecycle()
    val capture by CaptureBus.state.collectAsStateWithLifecycle()
    val transcription by TranscriptionBus.state.collectAsStateWithLifecycle()
    var model by rememberSaveable { mutableStateOf(app.geminiSettings.model()) }
    // Never persist the plaintext edit buffer in saved state or the database.
    var keyInput by remember { mutableStateOf("") }
    var hasKey by remember { mutableStateOf(app.geminiSettings.hasKey()) }
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var changing by remember { mutableStateOf(false) }
    var ready by remember { mutableStateOf(false) }
    var deleteId by remember { mutableStateOf<String?>(null) }
    val window = LocalActivity.current?.window
    val protectKey = keyInput.isNotEmpty()
    DisposableEffect(window, protectKey) {
        if (protectKey) window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        else window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }
    LaunchedEffect(app) {
        try { app.ready.await(); ready = true }
        catch (_: Exception) { message = "Could not open saved tests. Reopen IdeaMap to retry." }
    }
    BackHandler { onBack() }
    val selected = tests.firstOrNull { it.id == selectedId }
    val available = ready && !changing && !request.busy && capture.phase == CapturePhase.IDLE && !transcription.busy
    fun change(action: suspend () -> Unit) {
        changing = true; message = null
        scope.launch {
            try { action() }
            catch (e: CancellationException) { throw e }
            catch (e: IllegalArgumentException) { message = e.message ?: "Check your settings." }
            catch (_: Exception) { message = "Could not save this change. Please try again." }
            finally { changing = false }
        }
    }
    if (deleteId != null) AlertDialog(onDismissRequest = { deleteId = null },
        title = { Text("Delete synthetic test?") }, text = { Text("Remove this test and its saved result from the phone?") },
        confirmButton = { TextButton(onClick = {
            val id = deleteId!!; deleteId = null
            change { withContext(Dispatchers.IO) { app.syntheticRepository.delete(id); app.clearMapViews(id,synthetic=true) }; if (selectedId == id) selectedId = null }
        }) { Text("Delete") } }, dismissButton = { TextButton(onClick = { deleteId = null }) { Text("Cancel") } })
    Scaffold { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding).padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            item {
                TextButton(onClick = onBack) { Text("← Recordings") }
                Text("Gemini test lab", style = MaterialTheme.typography.headlineMedium)
                Text("Fictional examples · saved maps work offline")
                Text("Only the built-in example and map instructions are sent to Google when you tap Send. Your recordings and transcripts are not connected to this screen.")
            }
            item {
                Text("Settings", style = MaterialTheme.typography.titleLarge)
                Text(if (hasKey) "API key saved securely on this phone" else "Enter your own Gemini API key from Google AI Studio")
                OutlinedTextField(value = keyInput, onValueChange = { if (it.length <= 512) keyInput = it },
                    label = { Text(if (hasKey) "Replace API key (optional)" else "API key") }, modifier = Modifier.fillMaxWidth(),
                    visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    singleLine = true, enabled = !request.busy && !changing)
                OutlinedTextField(value = model, onValueChange = { if (it.length <= 90) model = it },
                    label = { Text("Gemini model ID") }, modifier = Modifier.fillMaxWidth(), singleLine = true, enabled = !request.busy && !changing)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(enabled = ready && !request.busy && !changing, onClick = {
                        val replacement = keyInput.trim(); val chosenModel = model.trim()
                        change {
                            withContext(Dispatchers.IO) { app.geminiSettings.save(chosenModel, replacement) }
                            keyInput = ""; model = chosenModel; hasKey = app.geminiSettings.hasKey(); message = "Settings saved. New tests use this model."
                        }
                    }) { Text("Save settings") }
                    TextButton(enabled = hasKey && !request.busy && !changing, onClick = {
                        change { withContext(Dispatchers.IO) { app.geminiSettings.forget() }; keyInput = ""; hasKey = false; message = "Saved key removed." }
                    }) { Text("Remove key") }
                }
                Text("Use a project with free-tier quota. Availability and limits depend on your Google account; a billing-enabled project may incur charges. The app does not enable billing.", style = MaterialTheme.typography.bodySmall)
            }
            item {
                (message ?: request.message)?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (request.busy) { LinearProgressIndicator(Modifier.fillMaxWidth()); Text("Sending one test request… No automatic retries. Keep the app open until it finishes.") }
                if (capture.phase != CapturePhase.IDLE || transcription.busy) Text("Finish recording or transcription before sending a test.")
                Text("Create a synthetic test", style = MaterialTheme.typography.titleLarge)
                Text("Each new test permits one send. Opening saved results does not contact Google.")
                SyntheticFixtures.all.forEach { fixture ->
                    OutlinedButton(enabled = available, onClick = {
                        change { selectedId = withContext(Dispatchers.IO) { app.syntheticRepository.create(fixture.id) } }
                    }) { Text(fixture.title) }
                }
            }
            if (selected != null) {
                item {
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("Test ${selected.id.take(8)} · ${selected.status}", style = MaterialTheme.typography.titleMedium)
                            Text("Model: ${selected.model}")
                            Text("Text to send", style = MaterialTheme.typography.titleMedium)
                            SelectionContainer { Text(selected.inputText) }
                            if (selected.status == "READY") Button(enabled = available && hasKey, onClick = { app.geminiController.send(selected.id) }) { Text("Send fictional text to Google once") }
                            else Text("This test cannot be sent again. Create a new test only if you want another API request.", style = MaterialTheme.typography.bodySmall)
                            selected.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                            selected.warnings?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                            if (selected.status == "SUCCEEDED") Button(onClick = { focusManager.clearFocus(); keyboard?.hide(); context.startActivity(Intent(context, MindMapActivity::class.java).putExtra(MindMapActivity.TEST_ID, selected.id)) }) { Text("Open mind map · offline") }
                            if (selected.status == "SUCCEEDED") Text(if (selected.warnings == null) "Map structure and source quotes validated" else "Map structure valid; source quotes need review")
                        }
                    }
                }
                selected.resultJson?.let { json -> item {
                    Text(if (selected.status == "SUCCEEDED") "Saved map JSON" else "Rejected response (kept for inspection)", style = MaterialTheme.typography.titleMedium)
                    SelectionContainer { Text(json, style = MaterialTheme.typography.bodySmall) }
                } }
            }
            item { Text("Saved tests", style = MaterialTheme.typography.titleLarge) }
            items(tests, key = { it.id }) { test ->
                Card(onClick = { selectedId = test.id }, modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text("${test.id.take(8)} · ${test.status}")
                            Text(SyntheticFixtures.all.firstOrNull { it.id == test.fixtureId }?.title ?: "Synthetic test")
                        }
                        TextButton(enabled = !request.busy && !changing && test.status != "SENDING", onClick = { deleteId = test.id }) { Text("Delete") }
                    }
                }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}
