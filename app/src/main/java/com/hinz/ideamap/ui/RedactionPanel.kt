package com.hinz.ideamap.ui

import android.content.Intent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hinz.ideamap.IdeaMapApp
import com.hinz.ideamap.cleanup.*
import com.hinz.ideamap.data.Session
import com.hinz.ideamap.models.ModelCatalog
import com.hinz.ideamap.redaction.*
import com.hinz.ideamap.render.MindMapActivity

@Composable fun RedactionPanel(app:IdeaMapApp,session:Session,cleanup:CleanupResult?,enabled:Boolean,onReview:()->Unit={},onModels:()->Unit={}) {
    val rows by app.redactions.drafts.collectAsStateWithLifecycle(initialValue=emptyList())
    val action by app.redactionActions.state.collectAsStateWithLifecycle()
    val row=rows.firstOrNull{it.sessionId==session.id}
    val selected=runCatching{SelectedTranscript.text(session.rawTranscript,cleanup)}.getOrNull()
    val stale=row!=null && selected!=row.source
    val model=ModelCatalog.privacyModel(app.getSharedPreferences("local-models", 0).getString(ModelCatalog.privacyPreference, null))
    val scanLabel = if (model == ModelCatalog.gguf) model.label else model.label.substringBefore(" · ")
    var phrase by rememberSaveable(session.id,row?.revision){mutableStateOf("")}
    var approved by remember(session.id,row?.revision,selected,row?.state){mutableStateOf(false)}
    var keptNames by remember(session.id, row?.revision) { mutableStateOf(emptyList<String>()) }
    var confirmation by remember(session.id,row?.revision){mutableStateOf<PreviewApproval?>(null)}
    var deleteMapDialog by remember(session.id){mutableStateOf(false)}
    var retryDialog by remember(session.id){mutableStateOf(false)}
    var showKey by remember(session.id){mutableStateOf(false)}
    val queue=remember(app){com.hinz.ideamap.queue.MapQueue(app)}
    var showSentPreview by rememberSaveable(session.id){mutableStateOf(false)}
    val context=LocalContext.current
    val uri=LocalUriHandler.current
    HorizontalDivider()
    Text(if(row?.state=="SUCCEEDED") "Your map" else "Create a private preview",style=MaterialTheme.typography.titleLarge)
    if(row?.state!="SUCCEEDED") Text("Hide identifying details on this phone, then review the exact text before sending it to Google.")
    if(row?.state=="QUEUED") {
        Text("Approved note queued · sends when online and within limits. Up to 3 attempts; at least 60 seconds between calls.")
        Button(onClick={app.redactionActions.run(session.id){queue.cancel(row)}}){Text("Cancel queued note")}
    }
    if(selected==null) { Text("Review and save your transcript first."); OutlinedButton(onClick=onReview){Text("Go to transcript")} }
    if(row?.attemptedAt==null && row?.state!="QUEUED") {
        PreviewScanControl(scanLabel,app.models.ready(model),row!=null,
            enabled && !action.busy && selected!=null,
            onScan={CleanupController(app).start(session.id,model.id,redaction=true)},onModels=onModels)
        Text("Privacy scan: $scanLabel. Review before sending.",style=MaterialTheme.typography.bodySmall)
    }
    if(!app.models.ready(model) && row?.attemptedAt!=null && row.state!="SUCCEEDED") OutlinedButton(onClick=onModels){Text("Set up local model")}
    if(action.id==session.id)action.message?.let{Text(it,color=MaterialTheme.colorScheme.error)}
    row?.error?.let{Text(it,color=MaterialTheme.colorScheme.error)}
    if(row!=null) {
        Text("Preview status: ${row.state.lowercase()}")
        if(stale && row.attemptedAt==null)Text("The selected transcript changed. Rebuild this preview before sending.",color=MaterialTheme.colorScheme.error)
        if(row.state=="SUCCEEDED") {
            Button(onClick={context.startActivity(Intent(context,MindMapActivity::class.java).putExtra(MindMapActivity.SESSION_ID,session.id))}){Text("Open map")}
            Text("Saved on this phone · available offline")
            TextButton(onClick={showSentPreview=!showSentPreview}){Text(if(showSentPreview)"Hide sent preview" else "View sent preview")}
        }
        if(row.state=="PREVIEW" || row.state=="QUEUED" || (row.attemptedAt!=null && (row.state!="SUCCEEDED" || showSentPreview))) {
            Text(if(row.attemptedAt==null) "Exact note text to send to Google" else "Approved outgoing note text",style=MaterialTheme.typography.titleMedium)
            if(row.attemptedAt==null)Text("Not sent yet. The app adds fixed map instructions and a JSON schema to this text.",style=MaterialTheme.typography.bodySmall)
            SelectionContainer { Text(buildAnnotatedString {
                var cursor=0
                for(m in RedactionRules.token.findAll(row.preview)) {
                    append(row.preview.substring(cursor,m.range.first))
                    withStyle(SpanStyle(background=MaterialTheme.colorScheme.secondaryContainer)){append(m.value)}
                    cursor=m.range.last+1
                }
                append(row.preview.substring(cursor))
            }) }
            TextButton(onClick={showKey=!showKey}){Text(if(showKey)"Hide local replacement key" else "Inspect replacement key · stays on phone")}
            if(showKey)SelectionContainer{Text(RedactionRules.mapping(row.mappingJson).entries.joinToString("\n"){"${it.key} = ${it.value}"}.ifEmpty{"No identifiers detected. Review carefully."})}
            if(row.state=="PREVIEW" && row.attemptedAt==null) {
                val nameSuggestions = NameSuggestions.find(row.preview, RedactionRules.mapping(row.mappingJson))
                    .filterNot { it in keptNames }
                for (name in nameSuggestions) {
                    Text("Also review $name elsewhere in the preview.")
                    Row {
                        TextButton(enabled = enabled && !stale && !action.busy, onClick = {
                            approved = false
                            app.redactionActions.run(session.id) { app.redactions.hide(session.id, row.revision, name) }
                        }) { Text("Hide $name") }
                        TextButton(onClick = { keptNames = keptNames + name }) { Text("Keep visible") }
                    }
                }

                for((key,value) in RedactionRules.mapping(row.mappingJson).filterKeys{it.startsWith("[PRIVATE_")}) {
                    Text("$key = $value")
                    TextButton(enabled=enabled && !stale,onClick={
                        approved=false
                        app.redactionActions.run(session.id){app.redactions.removeManual(session.id,row.revision,key)}
                    }){Text("Remove hiding for this phrase")}
                }
                OutlinedTextField(value=phrase,onValueChange={phrase=it.take(500)},label={Text("Additional name or phrase to hide")},modifier=Modifier.fillMaxWidth())
                OutlinedButton(enabled=enabled && !stale && phrase.isNotBlank(),onClick={
                    approved=false
                    val phraseToHide=phrase
                    app.redactionActions.run(session.id){app.redactions.hide(session.id,row.revision,phraseToHide)}
                }){Text("Hide every occurrence")}
                Text("After hiding more text, review the updated preview. To change a hidden phrase, remove it above and hide the corrected phrase.",style=MaterialTheme.typography.bodySmall)
                Row { Checkbox(checked=approved,onCheckedChange={approved=it},enabled=enabled && !stale)
                    Text("I reviewed the entire preview, including names and indirect identifiers, and approve this text for Google.",modifier=Modifier.weight(1f)) }
                val geminiModel=app.geminiSettings.model()
                Text("Destination: Google Gemini · $geminiModel. Your API project's billing and quota apply. Queues until online; retries DNS failures and HTTP 429/5xx up to 3 total attempts. Interrupted or uncertain sends need fresh review.")
                TextButton(onClick={uri.openUri("https://ai.google.dev/gemini-api/terms")}){Text("Google API data terms")}
                Button(enabled=enabled && approved && !stale && phrase.isBlank(),onClick={confirmation=PreviewApproval(session.id,row.revision,row.preview,geminiModel)}){Text("Approve and queue")}
                if(phrase.isNotBlank())Text("Hide the entered phrase or clear the field before approving.")
            }
        }
        if(row.state=="FAILED" && row.attemptedAt!=null && !row.resultJson.isNullOrBlank()) {
            Button(enabled=enabled && !action.busy && !stale,onClick={
                app.redactionActions.run(session.id){app.redactions.recoverSavedResult(session.id,row.revision)}
            }){Text("Recover saved result locally")}
            Text("Uses the response already saved on this phone. Nothing is sent to Google and no API quota is used.",style=MaterialTheme.typography.bodySmall)
            if(stale)Text("Selected transcript changed. The saved result belongs to the earlier transcript.",color=MaterialTheme.colorScheme.error)
        }
        if(row.state in listOf("FAILED","INTERRUPTED")) {
            Button(enabled=enabled,onClick={retryDialog=true}){Text("Review for another attempt")}
            if(retryDialog)AlertDialog(onDismissRequest={retryDialog=false},title={Text("Prepare another attempt?")},
                text={Text("The earlier request may have reached Google and used quota. This only reopens review; nothing is sent until you approve again. If you changed the transcript, rebuild the preview first.")},
                confirmButton={TextButton(onClick={retryDialog=false;approved=false;app.redactionActions.run(session.id){app.redactions.retry(session.id,row.revision)}}){Text("Reopen review")}},
                dismissButton={TextButton(onClick={retryDialog=false}){Text("Cancel")}})
        }
        if(row.state=="SUCCEEDED") {
            Text("Map saved on this phone. Original identifiers are restored only for local viewing.")
            TextButton(enabled=enabled,onClick={deleteMapDialog=true}){Text("Delete saved map")}
            if(deleteMapDialog)AlertDialog(onDismissRequest={deleteMapDialog=false},title={Text("Delete this saved map?")},
                text={Text("Your recording, transcript and replacement key stay on this phone. The preview will reopen for review. Mapping again requires new approval and uses API quota.")},
                confirmButton={TextButton(onClick={deleteMapDialog=false;approved=false;app.redactionActions.run(session.id){app.merges.deleteBase(session.id,row.revision);app.clearMapViews(session.id)}}){Text("Delete map")}},
                dismissButton={TextButton(onClick={deleteMapDialog=false}){Text("Cancel")}})

            row.warnings?.let{Text(it)}
        }
    }
    confirmation?.let { snapshot ->
        AlertDialog(onDismissRequest={confirmation=null},title={Text("Queue this preview for Google?")},
            text={Column(Modifier.heightIn(max=320.dp).verticalScroll(rememberScrollState())){
                Text("Model: ${snapshot.model}\nThis approval allows sending when online and up to 3 attempts on DNS or temporary HTTP failures. Only this redacted note plus fixed map instructions is sent. Audio, raw transcript and the replacement key stay on your phone.\n\n${snapshot.text}")
            }},confirmButton={TextButton(onClick={
                confirmation=null;approved=false
                app.redactionActions.run(session.id){queue.approve(snapshot)}
            }){Text("Queue approved note")}},dismissButton={TextButton(onClick={confirmation=null}){Text("Cancel")}})
    }
}

/** A missing model offers an actionable download instead of a faint, disabled scan button. */
@Composable internal fun PreviewScanControl(modelLabel:String,modelReady:Boolean,rebuild:Boolean,enabled:Boolean,onScan:()->Unit,onModels:()->Unit) {
    Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
        if(modelReady) {
            Button(enabled=enabled,onClick=onScan){Text(if(rebuild)"Rebuild preview from selected transcript" else "Prepare private preview")}
        } else {
            if (modelLabel == ModelCatalog.gguf.label) {
                Text("Link your existing GGUF file or download Qwen3 4B in Local models before scanning.")
                Button(enabled=enabled,onClick=onModels){Text("Set up GGUF")}
                return@Column
            }
            Text("$modelLabel is not installed, or its download is incomplete. Download it before scanning this note.")
            Button(enabled=enabled,onClick=onModels){Text("Download selected privacy model")}
        }
    }
}
