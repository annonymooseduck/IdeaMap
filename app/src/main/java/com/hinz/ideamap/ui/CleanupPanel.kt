package com.hinz.ideamap.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hinz.ideamap.IdeaMapApp
import com.hinz.ideamap.cleanup.*
import com.hinz.ideamap.data.*
import com.hinz.ideamap.models.ModelCatalog
import com.hinz.ideamap.redaction.SelectedTranscript
import kotlinx.coroutines.launch
import android.content.ClipData
import android.content.ClipboardManager
import android.os.Build
import android.os.PersistableBundle

@Composable fun CleanupPanel(app:IdeaMapApp,session:Session,canStart:Boolean,onModels:()->Unit,mapOnly:Boolean=false,onMap:()->Unit={},onReview:()->Unit={},onOpenMap:(()->Unit)?=null,openAdvanced:Int=0){
    val results by app.cleanup.observe().collectAsStateWithLifecycle(initialValue=emptyList())
    val reviewSave by app.reviewedDrafts.state.collectAsStateWithLifecycle()
    val result=results.firstOrNull{it.sessionId==session.id}
    if (mapOnly) { RedactionPanel(app,session,result,canStart,onReview,onModels,onOpenMap); return }
    var advanced by rememberSaveable(session.id) { mutableStateOf(false) }
    LaunchedEffect(openAdvanced) { if (openAdvanced > 0) advanced = true }
    var savedExpanded by rememberSaveable(session.id) { mutableStateOf(false) }
    var compare by rememberSaveable(session.id) { mutableStateOf(false) }
    val model = ModelCatalog.gguf
    var showRejected by remember(session.id){mutableStateOf(false)}
    var reportParts by remember(session.id){mutableStateOf<List<String>>(emptyList())}
    var nextPart by remember(session.id){mutableIntStateOf(0)}
    var copyMessage by remember(session.id){mutableStateOf<String?>(null)}
    val scope=rememberCoroutineScope();var saving by remember{mutableStateOf(false)};var error by remember{mutableStateOf<String?>(null)}
    val selectedDraft = runCatching { SelectedTranscript.text(session.rawTranscript, result) }.getOrNull()
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        if (result != null && (result.status == "RAW" || result.cleanText.isNotBlank())) {
            val draftTitle = when {
                result.status == "RAW" && selectedDraft != null -> "Saved selection: original transcript"
                result.status == "RAW" -> "Original transcript needs review"
                selectedDraft != null -> "Saved draft · available after restart"
                result.status in listOf("DONE", "REVIEW") -> "Saved draft from an earlier transcript"
                else -> "Previous saved draft · not selected"
            }
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceContainer,
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(draftTitle, style = MaterialTheme.typography.titleMedium)
                    if (selectedDraft != null) {
                        Button(
                            onClick = onMap,
                            enabled = canStart && !saving && !reviewSave.saving,
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("Continue to map") }
                    }
                    if (result.cleanText.isNotBlank()) {
                        TextButton(onClick = { savedExpanded = !savedExpanded }) {
                            Text(if (savedExpanded) "Hide saved draft" else "Read saved draft")
                        }
                        if (savedExpanded) SelectionContainer { Text(result.cleanText) }
                        if (!CleanupComparison.preservesMarkers(result.input, result.cleanText)) {
                            Text(
                                "This saved draft changed or removed an audio marker. Compare it with the original before using it.",
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                        if (result.input == result.cleanText) {
                            Text("No changes to the original transcript.", style = MaterialTheme.typography.bodySmall)
                        } else {
                            TextButton(onClick = { compare = !compare }) {
                                Text(if (compare) "Hide comparison" else "Compare original and saved draft")
                            }
                            if (compare) SelectionContainer { Text(CleanupComparison.report(result.input, result.cleanText)) }
                        }
                    }
                }
            }
        }

        if ((selectedDraft == null || advanced) &&
            session.transcriptionStatus == TranscriptionStatus.DONE && !session.rawTranscript.isNullOrBlank()
        ) {
            if (selectedDraft == null) {
                Text("Recommended: review repetition suggestions. No model needed; unclear speech stays unchanged.",
                    style = MaterialTheme.typography.bodySmall)
            }
            RepetitionReviewPanel(session.id, session.rawTranscript, canStart && !saving,
                saving = reviewSave.sessionId == session.id && reviewSave.saving,
                saveError = reviewSave.error.takeIf { reviewSave.sessionId == session.id },
                savedDraft = result?.takeIf { it.model == "local-repetition-v1" && it.status == "DONE" && it.input == session.rawTranscript }?.cleanText
            ) { draft, notes ->
                if(canStart && !saving) {
                    app.reviewedDrafts.save(session.id, session.rawTranscript, draft, notes)
                    reportParts=emptyList();nextPart=0
                }
            }
        }

        result?.error?.let{Text(it,color=MaterialTheme.colorScheme.error)}
        TextButton(onClick={advanced=!advanced}){Text(if(advanced)"Hide advanced tools" else "Advanced tools & debug report")}
        if(advanced) {
        OutlinedButton(enabled=!reviewSave.saving,onClick={
            scope.launch { try{
                val parts=reportParts.ifEmpty {
                    val version=app.packageManager.getPackageInfo(app.packageName,0).versionName ?: "unknown"
                    DebugReport.parts(DebugReport.build(session,app.cleanup.get(session.id),version,"${Build.MANUFACTURER} ${Build.MODEL}; Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",app.redactions.dao.get(session.id)))
                }
                val index=if(reportParts.isEmpty())0 else nextPart
                val text=if(parts.size==1)parts[index] else "IdeaMap debug report — part ${index+1}/${parts.size}\n"+parts[index]
                val clip=ClipData.newPlainText("IdeaMap debug report",text)
                clip.description.extras=PersistableBundle().apply{putBoolean("android.content.extra.IS_SENSITIVE",true)}
                app.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
                if(index+1<parts.size){reportParts=parts;nextPart=index+1;copyMessage="Copied part ${index+1}/${parts.size}. Paste it before copying the next part."}
                else{reportParts=emptyList();nextPart=0;copyMessage=if(parts.size==1)"Debug report copied. Paste it into the chat." else "Final part copied. Paste it to complete the report."}
            }catch(_:Exception){copyMessage="Could not copy the report. Please try again."} }
        }){Text(if(reportParts.isEmpty())"Copy debug report" else "Copy next part (${nextPart+1}/${reportParts.size})")}
        Text("Includes this recording's raw transcript, cleanup text and saved diagnostics.",style=MaterialTheme.typography.bodySmall)
        copyMessage?.let{Text(it)}
        Text("Optional model cleanup",style=MaterialTheme.typography.titleMedium)
        CleanupDiagnosticPanel(app,canStart && !saving)
        Text("${model.label} · ${if(app.getSharedPreferences("local-models",0).getBoolean("gpu",true)) "GPU preferred" else "CPU"} · original transcript always kept")
        Text("Model cleanup may miss repetitions or change meaning. Review its output. Nothing here is sent to Gemini.")
        Text("Next run: ${if(app.getSharedPreferences("local-models",0).getBoolean("sentence-trial",false)) SentenceSections.mode else "Standard sections"}",style=MaterialTheme.typography.bodySmall)
        TextButton(onClick=onModels,enabled=canStart && !saving){Text("Manage GGUF")}
        if(session.transcriptionStatus==TranscriptionStatus.DONE && !session.rawTranscript.isNullOrBlank()){
            Button(enabled=canStart && !saving && app.models.ready(model),onClick={CleanupController(app).start(session.id,model.id)}){Text(if(result==null)"Clean transcript locally" else "Retry cleanup from raw transcript")}
            TextButton(enabled=canStart && !saving,onClick={if(!CleanupBus.state.value.busy){saving=true;scope.launch{
                try{app.redactions.dao.invalidate(session.id);app.cleanup.save((result?:CleanupResult(session.id)).copy(status="RAW",input=session.rawTranscript, error=null));error=null}
                catch(_:Exception){error="Could not save that choice. Please retry."}finally{saving=false}
            }}}){Text("Use raw transcript")}
        }else Text("Finish transcription first.")
        if(result?.status=="RAW")Text("Using the original raw transcript. Use Read saved draft to compare an existing cleanup draft.")
        if(result?.status=="REVIEW")Text("Cleanup finished with original text kept in flagged sections. Open Read saved draft to review the result.")
        result?.reviewNotes?.let{Text(it)}
        if(result?.rejectedPreview!=null){
            TextButton(onClick={showRejected=!showRejected}){Text(if(showRejected)"Hide rejected output" else "Inspect rejected output · stays on phone")}
            if(showRejected)SelectionContainer{Text(result.rejectedPreview)}
        }
        error?.let{Text(it,color=MaterialTheme.colorScheme.error)}
        if(result!=null && result.elapsedMs>0){
            Text("${result.completedChunks}/${result.totalChunks} sections · ${duration(result.elapsedMs)} · highest sampled app memory ${result.memoryKb/1024} MB",style=MaterialTheme.typography.bodySmall)
            Text("Section mode: ${result.sectionMode}",style=MaterialTheme.typography.bodySmall)
            Text("Backend: ${result.backend}${result.backendNote?.let{" · $it"} ?: ""}",style=MaterialTheme.typography.bodySmall)
            Text("Model: ${result.model}",style=MaterialTheme.typography.bodySmall)
            if(result.batteryStart!=null && result.batteryEnd!=null)Text("Battery ${result.batteryStart}% → ${result.batteryEnd}% (coarse)",style=MaterialTheme.typography.bodySmall)
        }
        }
    }
}
