package com.hinz.ideamap.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hinz.ideamap.IdeaMapApp
import com.hinz.ideamap.cleanup.*
import com.hinz.ideamap.data.*
import com.hinz.ideamap.models.ModelCatalog
import kotlinx.coroutines.launch
import android.content.ClipData
import android.content.ClipboardManager
import android.os.Build
import android.os.PersistableBundle

@Composable fun CleanupPanel(app:IdeaMapApp,session:Session,canStart:Boolean,onModels:()->Unit){
    val results by app.cleanup.observe().collectAsStateWithLifecycle(initialValue=emptyList())
    val result=results.firstOrNull{it.sessionId==session.id}
    val model=ModelCatalog.cleanup.find{it.id==app.getSharedPreferences("local-models",0).getString("cleanup",ModelCatalog.small.id)}?:ModelCatalog.small
    var showRejected by remember(session.id){mutableStateOf(false)}
    var reportParts by remember(session.id){mutableStateOf<List<String>>(emptyList())}
    var nextPart by remember(session.id){mutableIntStateOf(0)}
    var copyMessage by remember(session.id){mutableStateOf<String?>(null)}
    val scope=rememberCoroutineScope();var saving by remember{mutableStateOf(false)};var error by remember{mutableStateOf<String?>(null)}
    Column(verticalArrangement=Arrangement.spacedBy(10.dp)){
        Text("Local cleanup",style=MaterialTheme.typography.titleLarge)
        if(session.transcriptionStatus==TranscriptionStatus.DONE && !session.rawTranscript.isNullOrBlank()) {
            RepetitionReviewPanel(session.id, session.rawTranscript, canStart && !saving) { draft, notes ->
                if(canStart && !saving && !CleanupBus.state.value.busy) {
                    saving=true
                    CleanupBus.state.value=CleanupState(session.id,"Saving reviewed draft…")
                    scope.launch {
                        try {
                            check(app.repository.get(session.id)?.rawTranscript == session.rawTranscript)
                            app.cleanup.save(CleanupResult(session.id,status="DONE",model="local-repetition-v1",
                                input=session.rawTranscript,cleanText=draft,reviewNotes=notes,
                                backend="Local rules · no model",sectionMode="Reviewed repetitions"))
                            error=null
                            copyMessage="Reviewed draft saved."
                            reportParts=emptyList();nextPart=0
                        } catch(_:Exception) { error="Could not save the reviewed draft. Please retry." }
                        finally { saving=false;CleanupBus.state.value=CleanupState() }
                    }
                }
            }
        }
        OutlinedButton(onClick={
            try{
                val parts=reportParts.ifEmpty {
                    val version=app.packageManager.getPackageInfo(app.packageName,0).versionName ?: "unknown"
                    DebugReport.parts(DebugReport.build(session,result,version,"${Build.MANUFACTURER} ${Build.MODEL}; Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"))
                }
                val index=if(reportParts.isEmpty())0 else nextPart
                val text=if(parts.size==1)parts[index] else "IdeaMap debug report — part ${index+1}/${parts.size}\n"+parts[index]
                val clip=ClipData.newPlainText("IdeaMap debug report",text)
                clip.description.extras=PersistableBundle().apply{putBoolean("android.content.extra.IS_SENSITIVE",true)}
                app.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
                if(index+1<parts.size){reportParts=parts;nextPart=index+1;copyMessage="Copied part ${index+1}/${parts.size}. Paste it before copying the next part."}
                else{reportParts=emptyList();nextPart=0;copyMessage=if(parts.size==1)"Debug report copied. Paste it into the chat." else "Final part copied. Paste it to complete the report."}
            }catch(_:Exception){copyMessage="Could not copy the report. Please try again."}
        }){Text(if(reportParts.isEmpty())"Copy debug report" else "Copy next part (${nextPart+1}/${reportParts.size})")}
        Text("Includes this recording's raw transcript, cleanup text and saved diagnostics.",style=MaterialTheme.typography.bodySmall)
        copyMessage?.let{Text(it)}
        Text("Optional model cleanup",style=MaterialTheme.typography.titleMedium)
        CleanupDiagnosticPanel(app,model,canStart && !saving)
        Text("${model.label} · ${if(app.getSharedPreferences("local-models",0).getBoolean("gpu",true)) "GPU preferred" else "CPU"} · original transcript always kept")
        Text("Model cleanup may miss repetitions or change meaning. Review its output. Nothing here is sent to Gemini.")
        Text("Next run: ${if(app.getSharedPreferences("local-models",0).getBoolean("sentence-trial",false)) SentenceSections.mode else "Standard sections"}",style=MaterialTheme.typography.bodySmall)
        TextButton(onClick=onModels,enabled=canStart && !saving){Text("Choose / download cleanup model")}
        if(session.transcriptionStatus==TranscriptionStatus.DONE && !session.rawTranscript.isNullOrBlank()){
            Button(enabled=canStart && !saving && app.models.ready(model),onClick={CleanupController(app).start(session.id,model.id)}){Text(if(result==null)"Clean transcript locally" else "Retry cleanup from raw transcript")}
            TextButton(enabled=canStart && !saving,onClick={if(!CleanupBus.state.value.busy){saving=true;scope.launch{
                try{app.cleanup.save((result?:CleanupResult(session.id)).copy(status="RAW",input=session.rawTranscript, error=null));error=null}
                catch(_:Exception){error="Could not save that choice. Please retry."}finally{saving=false}
            }}}){Text("Use raw transcript")}
        }else Text("Finish transcription first.")
        if(result?.status=="RAW")Text("Using the original raw transcript. Any cleanup draft is kept below for comparison.")
        if(result?.status=="REVIEW")Text("Cleanup finished with original text kept in flagged sections. Review the result below.")
        result?.reviewNotes?.let{Text(it)}
        if(result?.rejectedPreview!=null){
            TextButton(onClick={showRejected=!showRejected}){Text(if(showRejected)"Hide rejected output" else "Inspect rejected output · stays on phone")}
            if(showRejected)SelectionContainer{Text(result.rejectedPreview)}
        }
        result?.error?.let{Text(it,color=MaterialTheme.colorScheme.error)}
        error?.let{Text(it,color=MaterialTheme.colorScheme.error)}
        if(!result?.cleanText.isNullOrBlank()){
            Text(when(result?.status){"DONE"->if(result.cleanText==result.input)"Original text retained · no edits saved" else "Cleaned text · review against original";"REVIEW"->"Text for review · flagged sections kept original";else->"Saved cleanup draft · not selected for use"})
            SelectionContainer{Text(result!!.cleanText)}
        }
        if(result!=null && result.elapsedMs>0){
            Text("${result.completedChunks}/${result.totalChunks} sections · ${duration(result.elapsedMs)} · highest sampled app memory ${result.memoryKb/1024} MB",style=MaterialTheme.typography.bodySmall)
            Text("Section mode: ${result.sectionMode}",style=MaterialTheme.typography.bodySmall)
            Text("Backend: ${result.backend}${result.backendNote?.let{" · $it"} ?: ""}",style=MaterialTheme.typography.bodySmall)
            Text("Model: ${result.model}",style=MaterialTheme.typography.bodySmall)
            if(result.batteryStart!=null && result.batteryEnd!=null)Text("Battery ${result.batteryStart}% → ${result.batteryEnd}% (coarse)",style=MaterialTheme.typography.bodySmall)
        }
    }
}
