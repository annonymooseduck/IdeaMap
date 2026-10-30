package com.hinz.ideamap.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.os.PersistableBundle
import androidx.compose.runtime.*
import androidx.compose.material3.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hinz.ideamap.IdeaMapApp
import com.hinz.ideamap.cleanup.*
import com.hinz.ideamap.models.LocalModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

@Composable fun CleanupDiagnosticPanel(app:IdeaMapApp,model:LocalModel,canStart:Boolean){
    val state by CleanupBus.state.collectAsStateWithLifecycle()
    var report by remember{mutableStateOf("")}
    var message by remember{mutableStateOf<String?>(null)}
    var next by remember{mutableIntStateOf(0)}
    var parts by remember{mutableStateOf<List<String>>(emptyList())}
    LaunchedEffect(state.busy){
        if(!state.busy){
            report=withContext(Dispatchers.IO){try{android.util.AtomicFile(File(app.noBackupFilesDir,"cleanup-synthetic.txt")).openRead().bufferedReader().use{it.readText()}}catch(_:Exception){""}}
            next=0;parts=emptyList()
        }
    }
    OutlinedButton(enabled=canStart && !state.busy && app.models.ready(model),onClick={
        message=null;CleanupController(app).start("synthetic",model.id,synthetic=true)
    }){Text("Compare cleanup prompts")}
    Text("Runs both prompts on 12 built-in examples (24 responses), including repetition inside sentences, unpunctuated speech and preservation controls. Uses the selected model; allow a few minutes. The candidate only runs here. Recordings and their cleanup results are unchanged.",style=MaterialTheme.typography.bodySmall)
    if(state.id=="synthetic"){
        Text(state.message ?: "Running synthetic test…")
        TextButton(onClick={CleanupController(app).stop()}){Text("Stop synthetic test")}
    }
    if(report.isNotEmpty()){
        OutlinedButton(enabled=!state.busy,onClick={try{
            val chunks=parts.ifEmpty{DebugReport.parts(report)}
            val index=if(parts.isEmpty())0 else next
            val text=(if(chunks.size>1)"Synthetic report part ${index+1}/${chunks.size}\n" else "")+chunks[index]
            val clip=ClipData.newPlainText("IdeaMap synthetic cleanup test",text)
            clip.description.extras=PersistableBundle().apply{putBoolean("android.content.extra.IS_SENSITIVE",true)}
            app.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
            if(index+1<chunks.size){parts=chunks;next=index+1;message="Part ${index+1}/${chunks.size} copied. Paste before copying the next part."}
            else{parts=emptyList();next=0;message="Synthetic report copied. Paste it into the chat."}
        }catch(_:Exception){message="Could not copy synthetic report. Please retry."}}){Text(if(parts.isEmpty())"Copy synthetic test report" else "Copy next synthetic report part")}
        Text("Saved synthetic report available. It includes exact responses and validation outcomes.",style=MaterialTheme.typography.bodySmall)
    }
    message?.let{Text(it)}
}
