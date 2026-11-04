package com.hinz.ideamap.redaction

import com.hinz.ideamap.audio.*
import com.hinz.ideamap.cleanup.*
import com.hinz.ideamap.models.DownloadBus
import com.hinz.ideamap.stt.TranscriptionBus
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow

data class RedactionActionState(val id:String?=null,val busy:Boolean=false,val message:String?=null)
class RedactionActions(private val scope:CoroutineScope) {
    val state=MutableStateFlow(RedactionActionState())
    @Synchronized fun run(id:String,action:suspend()->Unit) {
        if(state.value.busy || CleanupBus.state.value.busy || TranscriptionBus.state.value.busy || DownloadBus.state.value.busy || CaptureBus.state.value.phase!=CapturePhase.IDLE)return
        val current=CleanupBus.state.value
        if(!CleanupBus.state.compareAndSet(current,CleanupState(id,"Saving preview or sending approved text…")))return
        state.value=RedactionActionState(id,true)
        scope.launch {
            var message:String?=null
            try{action()}catch(e:CancellationException){throw e}
            catch(e:Exception){message=if(e is IllegalArgumentException || e is IllegalStateException)e.message else "Could not complete this action. Your saved note is kept."}
            finally{state.value=RedactionActionState(id,message=message);CleanupBus.state.value=CleanupState()}
        }
    }
}
object SelectedTranscript {
    fun text(raw:String?,cleanup:CleanupResult?):String {
        check(!raw.isNullOrBlank() && cleanup!=null && cleanup.input==raw){"Save a reviewed draft or choose Use raw transcript before preparing redactions."}
        val text=when(cleanup.status){"RAW"->raw;"DONE","REVIEW"->cleanup.cleanText;else->error("Finish reviewing the transcript first.")}
        check(text.isNotBlank()){ "The selected transcript is empty." }
        return text
    }
}
