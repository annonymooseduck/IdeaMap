package com.hinz.ideamap.ui

import android.content.Intent
import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hinz.ideamap.IdeaMapApp
import com.hinz.ideamap.models.*
import com.hinz.ideamap.cleanup.CleanupBus
import com.hinz.ideamap.stt.TranscriptionBus
import com.hinz.ideamap.audio.*
import kotlinx.coroutines.*

private data class StorageAction(
    val title: String,
    val description: String,
    val button: String,
    val success: String,
    val run: () -> Unit,
)

@Composable fun LocalModelsScreen(app:IdeaMapApp,onBack:()->Unit){
    val context = LocalContext.current
    BackHandler{onBack()}
    val download by DownloadBus.state.collectAsStateWithLifecycle()
    val cleanup by CleanupBus.state.collectAsStateWithLifecycle()
    val transcription by TranscriptionBus.state.collectAsStateWithLifecycle()
    val capture by CaptureBus.state.collectAsStateWithLifecycle()
    val busy=download.busy || cleanup.busy || transcription.busy || capture.phase!=CapturePhase.IDLE
    val prefs=remember{app.getSharedPreferences("local-models",0)}
    var sentenceTrial by remember{mutableStateOf(prefs.getBoolean("sentence-trial",false))}
    var gpu by remember{mutableStateOf(prefs.getBoolean("gpu",true))}
    var revision by remember{mutableIntStateOf(0)}
    var storageAction by remember { mutableStateOf<StorageAction?>(null) }
    val scope=rememberCoroutineScope()
    val showBenchmark = com.hinz.ideamap.BuildConfig.DEBUG && com.hinz.ideamap.BuildConfig.GGUF_PROBE
    val ggufSelector = rememberGgufModelSelector(prefs, busy) { revision++ }
    val controlsBusy = busy || ggufSelector.verifying
    val modelStorage by produceState<Map<String, Long?>>(emptyMap(), revision, download.busy) {
        value = withContext(Dispatchers.IO) {
            ModelCatalog.all.associate { model ->
                model.id to runCatching { app.models.managedModelBytes(model) }.getOrNull()
            }
        }
    }
    val retiredBytes by produceState<Long?>(null, revision) {
        value = withContext(Dispatchers.IO) { runCatching { app.models.retiredModelBytes() }.getOrNull() }
    }
    fun size(bytes: Long) = Formatter.formatFileSize(context, bytes)

    storageAction?.let { action ->
        AlertDialog(
            onDismissRequest = { storageAction = null },
            title = { Text(action.title) },
            text = { Text(action.description) },
            dismissButton = { TextButton(onClick = { storageAction = null }) { Text("Cancel") } },
            confirmButton = {
                TextButton(enabled = !controlsBusy, onClick = {
                    if (CleanupBus.state.value.busy || TranscriptionBus.state.value.busy ||
                        CaptureBus.state.value.phase != CapturePhase.IDLE) return@TextButton
                    val current = DownloadBus.state.value
                    if (current.busy || !DownloadBus.state.compareAndSet(current, DownloadState("storage-maintenance", message = "Updating model storage…"))) return@TextButton
                    storageAction = null
                    scope.launch(start = CoroutineStart.UNDISPATCHED) {
                        var message = action.success
                        try {
                            withContext(NonCancellable + Dispatchers.IO) { action.run() }
                        } catch (_: Exception) {
                            message = "Could not finish updating model storage. Try again when local processing is idle."
                        } finally {
                            revision++
                            DownloadBus.state.value = DownloadState(message = message)
                        }
                    }
                }) { Text(action.button) }
            },
        )
    }
    Scaffold{padding->LazyColumn(Modifier.fillMaxSize().padding(padding).padding(horizontal=20.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
        item{TextButton(onClick=onBack){Text("← Back")};Text("Local models",style=MaterialTheme.typography.headlineMedium)}
        if (showBenchmark) item {
            Button(
                onClick = { context.startActivity(Intent().setClassName(context, "com.hinz.ideamap.probe.GgufProbeActivity")) },
                enabled = !controlsBusy,
            ) {
                Text("Experimental GGUF benchmark")
            }
        }
        item{Text("Whisper transcribes recordings. Qwen3 4B GGUF cleans transcripts and scans for names. Both run on this phone.")}
        item{download.message?.let{Text(it)}}
        retiredBytes?.takeIf { it > 0 }?.let { bytes ->
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Files from older models", style = MaterialTheme.typography.titleMedium)
                        Text("${size(bytes)} · Old downloads and cache")
                        TextButton(enabled = !controlsBusy, onClick = {
                            storageAction = StorageAction(
                                "Remove old model files?",
                                "Free ${size(bytes)} of old model downloads and cache. Whisper and Qwen3 4B GGUF stay available.",
                                "Remove", "Old model files removed.", app.models::removeRetiredModelFiles,
                            )
                        }) { Text("Remove old model files") }
                    }
                }
            }
        }
        for(model in ModelCatalog.all)item(key=model.id){
            val downloaded=remember(model.id,download,revision){app.models.managedReady(model)}
            val managedBytes = modelStorage[model.id]
            val hasManagedFiles = remember(model.id, download.busy, revision) { app.models.directory(model).exists() }
            val linked by produceState(false, model.id, revision) {
                value = model == ModelCatalog.gguf && withContext(Dispatchers.IO) { app.models.linkedGgufReady() }
            }
            val installed = downloaded || linked
            val status = when {
                downloaded && linked -> "Downloaded copy in use · another file is linked"
                downloaded -> "Downloaded and available offline"
                linked -> "Linked file available offline"
                else -> "Setup needed"
            }
            Card(Modifier.fillMaxWidth()){Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                Text(model.label,style=MaterialTheme.typography.titleMedium)
                Text("${model.bytes/1_000_000} MB · $status")
                if(download.id==model.id){
                    LinearProgressIndicator(progress={download.bytes.toFloat()/model.bytes},modifier=Modifier.fillMaxWidth())
                    Text("${download.bytes/1_000_000} / ${model.bytes/1_000_000} MB · checking integrity before use")
                    TextButton(onClick={app.startService(Intent(app,ModelDownloadService::class.java).setAction("STOP"))}){Text("Cancel download")}
                }else if(!installed)Button(enabled=!controlsBusy,onClick={
                    if(DownloadBus.state.value.busy || CleanupBus.state.value.busy || TranscriptionBus.state.value.busy)return@Button
                    DownloadBus.state.value=DownloadState(model.id)
                    try{ContextCompat.startForegroundService(app,Intent(app,ModelDownloadService::class.java).putExtra("model",model.id))}
                    catch(_:Exception){DownloadBus.state.value=DownloadState(message="Could not start download. Reopen IdeaMap and retry.")}
                }){Text("Download · ${model.bytes/1_000_000} MB")}
                if (model == ModelCatalog.gguf) GgufModelSelector(ggufSelector, enabled = !controlsBusy)
                if (hasManagedFiles && modelStorage.containsKey(model.id)) {
                    Text(if (managedBytes == null) "Storage size unavailable" else "On this device · ${size(managedBytes)} downloaded")
                }
                if (hasManagedFiles) {
                    TextButton(enabled = !controlsBusy, onClick = {
                        val detail = when (model) {
                            ModelCatalog.gguf -> "Remove the downloaded GGUF copy. Any linked file stays available."
                            else -> "Remove this model’s downloaded files."
                        }
                        storageAction = StorageAction(
                            "Remove ${model.label}?", detail, "Remove", "${model.label} download removed.",
                            { app.models.remove(model) },
                        )
                    }) { Text("Remove downloaded files") }
                }
            }}
        }
        item{Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){Switch(checked=gpu,enabled=!controlsBusy,onCheckedChange={gpu=it;prefs.edit().putBoolean("gpu",it).apply()});Text("Use GPU for cleanup and privacy scans")};Text("Speech transcription uses CPU.")}
        item{Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){Switch(checked=sentenceTrial,enabled=!controlsBusy,onCheckedChange={sentenceTrial=it;prefs.edit().putBoolean("sentence-trial",it).apply()});Text("Sentence-by-sentence cleanup trial")};Text("Off keeps standard cleanup. On processes each punctuation-delimited sentence separately, with a 200-character cap for long sentences. May take longer. Synthetic tests are unchanged.")}
        item{Text("Model files: Hugging Face (including its download CDN). Whisper: MIT. Qwen3: Apache 2.0. Only download requests go to these hosts; processing is local.",style=MaterialTheme.typography.bodySmall);Spacer(Modifier.height(20.dp))}
    }}
}
