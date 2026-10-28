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

@Composable fun CleanupPanel(app:IdeaMapApp,session:Session,canStart:Boolean,onModels:()->Unit){
    val results by app.cleanup.observe().collectAsStateWithLifecycle(initialValue=emptyList())
    val result=results.firstOrNull{it.sessionId==session.id}
    val model=ModelCatalog.cleanup.find{it.id==app.getSharedPreferences("local-models",0).getString("cleanup",ModelCatalog.small.id)}?:ModelCatalog.small
    var showRejected by remember(session.id){mutableStateOf(false)}
    val scope=rememberCoroutineScope();var saving by remember{mutableStateOf(false)};var error by remember{mutableStateOf<String?>(null)}
    Column(verticalArrangement=Arrangement.spacedBy(10.dp)){
        Text("Local cleanup",style=MaterialTheme.typography.titleLarge)
        Text("${model.label} · CPU · original transcript always kept")
        Text("Cleanup removes fillers and false starts. Review both versions: a small model can still change meaning. Nothing here is sent to Gemini.")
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
            Text(when(result?.status){"DONE"->if(result.cleanText==result.input)"Original text retained · no edits returned" else "Cleaned text · review against original";"REVIEW"->"Text for review · flagged sections kept original";else->"Saved cleanup draft · not selected for use"})
            SelectionContainer{Text(result!!.cleanText)}
        }
        if(result!=null && result.elapsedMs>0){
            Text("${result.completedChunks}/${result.totalChunks} sections · ${duration(result.elapsedMs)} · highest sampled app memory ${result.memoryKb/1024} MB",style=MaterialTheme.typography.bodySmall)
            Text("Model: ${result.model}",style=MaterialTheme.typography.bodySmall)
            if(result.batteryStart!=null && result.batteryEnd!=null)Text("Battery ${result.batteryStart}% → ${result.batteryEnd}% (coarse)",style=MaterialTheme.typography.bodySmall)
        }
    }
}
