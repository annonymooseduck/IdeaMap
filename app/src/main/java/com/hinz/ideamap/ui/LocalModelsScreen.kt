package com.hinz.ideamap.ui

import android.content.Intent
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
    var selected by remember{mutableStateOf(ModelCatalog.cleanup.find { it.id == prefs.getString("cleanup", null) }?.id ?: ModelCatalog.small.id)}
    var privacy by remember { mutableStateOf(ModelCatalog.privacyModel(prefs.getString(ModelCatalog.privacyPreference, null)).id) }
    var revision by remember{mutableIntStateOf(0)}
    var deleting by remember{mutableStateOf(false)}
    var error by remember{mutableStateOf<String?>(null)}
    val scope=rememberCoroutineScope()
    val showGguf = com.hinz.ideamap.BuildConfig.DEBUG && com.hinz.ideamap.BuildConfig.GGUF_PROBE
    val ggufSelector = if (showGguf) rememberGgufPrivacySelector(prefs, busy || deleting) {
        privacy = ModelCatalog.ggufPrivacy.id
    } else null
    val controlsBusy = busy || deleting || ggufSelector?.verifying == true
    val retired = ModelCatalog.retiredTrial
    val visibleModels = remember(revision) {
        if (app.models.directory(retired).exists()) ModelCatalog.all + retired else ModelCatalog.all
    }
    Scaffold{padding->LazyColumn(Modifier.fillMaxSize().padding(padding).padding(horizontal=20.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
        item{TextButton(onClick=onBack){Text("← Back")};Text("Local models",style=MaterialTheme.typography.headlineMedium)}
        if (showGguf) item {
            Button(
                onClick = { context.startActivity(Intent().setClassName(context, "com.hinz.ideamap.probe.GgufProbeActivity")) },
                enabled = !controlsBusy,
            ) {
                Text("Experimental GGUF benchmark")
            }
        }
        if (ggufSelector != null) item {
            GgufPrivacySelector(
                selector = ggufSelector,
                selected = privacy == ModelCatalog.ggufPrivacy.id,
                enabled = !controlsBusy,
            )
        }
        item{Text("Download once, use offline. Models stay on this phone across app updates. Downloads use internet (Wi-Fi recommended); audio and transcripts are never uploaded. Clearing app data or uninstalling removes models too.")}
        item{Text("Choose a model for optional cleanup and a separate model for privacy scans. Qwen3 4B is the default for privacy scans and needs more available RAM.")}
        item{Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){Switch(checked=gpu,enabled=!controlsBusy,onCheckedChange={gpu=it;prefs.edit().putBoolean("gpu",it).apply()});Text("Use GPU for LiteRT cleanup and privacy scans")};Text("LiteRT falls back to CPU if GPU setup fails. Speech transcription uses CPU.")}
        item{Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){Switch(checked=sentenceTrial,enabled=!controlsBusy,onCheckedChange={sentenceTrial=it;prefs.edit().putBoolean("sentence-trial",it).apply()});Text("Sentence-by-sentence cleanup trial")};Text("Off keeps standard cleanup. On sends each punctuation-delimited sentence separately, with a 200-character cap for long sentences. May take longer. Synthetic tests are unchanged.")}
        item{(error?:download.message)?.let{Text(it)}}
        for(model in visibleModels)item(key=model.id){
            val installed=remember(model.id,download,revision){app.models.ready(model)}
            Card(Modifier.fillMaxWidth()){Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                Text(model.label,style=MaterialTheme.typography.titleMedium)
                if (model == retired) {
                    Text("Remove the retired trial to reclaim storage.")
                } else {
                    Text("${model.bytes/1_000_000} MB · ${if(installed) "Installed — available offline" else "Not installed (or download incomplete)"}")
                    if(download.id==model.id){
                        LinearProgressIndicator(progress={download.bytes.toFloat()/model.bytes},modifier=Modifier.fillMaxWidth())
                        Text("${download.bytes/1_000_000} / ${model.bytes/1_000_000} MB · checking integrity before use")
                        TextButton(onClick={app.startService(Intent(app,ModelDownloadService::class.java).setAction("STOP"))}){Text("Cancel download")}
                    }else if(!installed)Button(enabled=!controlsBusy,onClick={
                        if(DownloadBus.state.value.busy || CleanupBus.state.value.busy || TranscriptionBus.state.value.busy)return@Button
                        error=null;DownloadBus.state.value=DownloadState(model.id)
                        try{ContextCompat.startForegroundService(app,Intent(app,ModelDownloadService::class.java).putExtra("model",model.id))}
                        catch(_:Exception){DownloadBus.state.value=DownloadState(message="Could not start download. Reopen IdeaMap and retry.")}
                    }){Text("Download · ${model.bytes/1_000_000} MB")}
                    if(model in ModelCatalog.cleanup)TextButton(enabled=!controlsBusy,onClick={selected=model.id;prefs.edit().putString("cleanup",model.id).apply()}){Text(if(selected==model.id)"Selected for cleanup" else "Select for cleanup")}
                    if (model in ModelCatalog.privacy) TextButton(enabled = !controlsBusy, onClick = {
                        privacy = model.id
                        prefs.edit().putString(ModelCatalog.privacyPreference, model.id).apply()
                    }) { Text(if (privacy == model.id) "Selected for privacy scan" else "Select for privacy scan") }
                }
                TextButton(enabled=!controlsBusy,onClick={if(!DownloadBus.state.value.busy && !CleanupBus.state.value.busy && !TranscriptionBus.state.value.busy){deleting=true;DownloadBus.state.value=DownloadState(model.id,message="Removing model…");scope.launch{
                    try{withContext(NonCancellable+Dispatchers.IO){app.models.remove(model)};revision++}
                    catch(_:Exception){error="Could not remove model. Try again."}finally{deleting=false;DownloadBus.state.value=DownloadState()}
                }}}){Text("Remove model / incomplete download")}
            }}
        }
        item{Text("Model files: Hugging Face (including its download CDN). Whisper: MIT. Qwen3: Apache 2.0. Only download requests go to these hosts; processing is local.",style=MaterialTheme.typography.bodySmall);Spacer(Modifier.height(20.dp))}
    }}
}
