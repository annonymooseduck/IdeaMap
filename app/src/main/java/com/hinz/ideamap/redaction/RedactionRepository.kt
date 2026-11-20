package com.hinz.ideamap.redaction

import com.hinz.ideamap.gemini.*
import kotlinx.coroutines.*
import java.util.UUID

/** The network boundary receives only this approved preview, never the local mapping or source. */
data class ApprovedNote internal constructor(val text:String)
interface NoteGateway { suspend fun generateNote(note:ApprovedNote,model:String,key:String):String }
data class PreviewApproval(val sessionId:String,val revision:String,val text:String,val model:String)

class RedactionRepository(val dao:RedactionDao,private val source:suspend(String)->String,
    private val settings:GeminiPreferences,private val gateway:NoteGateway) {
    val drafts=dao.observe()
    suspend fun begin(id:String,scanModel:String):RedactionDraft {
        val text=source(id)
        require(text.isNotBlank() && text.length<=20_000){"Use a note of up to 20,000 characters for this milestone."}
        val redacted=RedactionRules.redact(text)
        val draft=RedactionDraft(id,UUID.randomUUID().toString(),text,redacted.text,RedactionRules.mappingJson(redacted.mapping),scanModel=scanModel)
        if(dao.insert(draft)==-1L)check(dao.restart(id,draft.revision,text,draft.preview,draft.mappingJson,scanModel)==1){"This recording has already been sent or is being scanned."}
        return draft
    }
    suspend fun complete(draft:RedactionDraft,entities:List<EntityMention>) {
        check(source(draft.sessionId)==draft.source){"Selected transcript changed. Prepare again."}
        val result=RedactionRules.redact(draft.preview,entities,RedactionRules.mapping(draft.mappingJson))
        check(dao.scanned(draft.sessionId,draft.revision,result.text,RedactionRules.mappingJson(result.mapping))==1)
    }
    suspend fun hide(id:String,revision:String,phrase:String) {
        val draft=checkNotNull(dao.get(id))
        check(draft.revision==revision && draft.state=="PREVIEW" && draft.attemptedAt==null)
        require(phrase.isNotBlank() && draft.preview.contains(phrase)){"Enter the exact text visible in the preview."}
        val result=RedactionRules.redact(draft.preview,listOf(EntityMention(phrase,"PRIVATE")),RedactionRules.mapping(draft.mappingJson))
        require(result.text!=draft.preview){"Choose text outside an existing placeholder."}
        check(dao.edit(id,revision,UUID.randomUUID().toString(),result.text,RedactionRules.mappingJson(result.mapping))==1){"Preview changed. Reopen it before editing."}
    }
    suspend fun removeManual(id:String,revision:String,key:String) {
        val draft=checkNotNull(dao.get(id))
        check(draft.revision==revision && draft.state=="PREVIEW" && draft.attemptedAt==null)
        require(Regex("""\[PRIVATE_\d+]""").matches(key))
        val mapping=RedactionRules.mapping(draft.mappingJson).toMutableMap()
        val original=checkNotNull(mapping.remove(key))
        val preview=RedactionRules.restore(draft.preview,mapOf(key to original))
        check(dao.edit(id,revision,UUID.randomUUID().toString(),preview,RedactionRules.mappingJson(mapping))==1)
    }
    suspend fun deleteMap(id:String,revision:String) {
        check(dao.deleteMap(id,revision,UUID.randomUUID().toString())==1){"Map state changed. Reopen this recording."}
    }
    suspend fun retry(id:String,revision:String) {
        check(dao.retry(id,revision,UUID.randomUUID().toString())==1) { "Request state changed. Reopen this recording." }
    }
    private fun validateResult(raw:String,draft:RedactionDraft,groundQuestions:Boolean=false):MapValidation {
        val valid=MapContract.validate(raw,draft.preview,groundQuestions)
        val known=RedactionRules.token.findAll(draft.preview).map{it.value}.toSet()
        check(RedactionRules.token.findAll(valid.formattedJson).all{it.value in known}){"Google changed a placeholder."}
        return valid
    }
    /** Revalidate the retained response locally; no API key, transport or queue is used. */
    suspend fun recoverSavedResult(id:String,revision:String) {
        val draft=checkNotNull(dao.get(id)){"Saved result not found."}
        check(draft.revision==revision && draft.state=="FAILED" && draft.attemptedAt!=null){"Result state changed. Reopen this recording."}
        val raw=checkNotNull(draft.resultJson?.takeIf{it.isNotBlank()}){"No Google result was retained. Nothing to recover locally."}
        check(source(id)==draft.source){"Selected transcript changed. The saved result belongs to the earlier transcript."}
        val valid=try { validateResult(raw,draft) }
            catch(e:InvalidMap){throw IllegalStateException("Saved result could not be recovered: ${e.message} Your saved response is kept.")}
        check(dao.recoverResult(id,revision,raw,UUID.randomUUID().toString(),valid.formattedJson,
            valid.warnings.joinToString("\n").ifEmpty{null})==1){"Result state changed. Reopen this recording."}
    }
    suspend fun send(approval:PreviewApproval,queued:Boolean=false) {
        val draft=checkNotNull(dao.get(approval.sessionId))
        check((if(queued) draft.state=="QUEUED" else draft.state=="PREVIEW" && draft.attemptedAt==null) && draft.revision==approval.revision && draft.preview==approval.text){"Preview changed or already sent. Review again."}
        check(source(draft.sessionId)==draft.source){"Selected transcript changed. Prepare a new preview."}
        require(GeminiClient.validModel(approval.model)){"Choose a valid Gemini model in settings."}
        val key=settings.key();check(!key.isNullOrBlank()){"Save your Gemini API key in settings first."}
        if((if(queued) dao.claimQueued(draft.sessionId,draft.revision,System.currentTimeMillis()) else dao.claim(draft.sessionId,draft.revision,System.currentTimeMillis(),approval.model))!=1)return
        var stage="request"
        var received:String?=null
        try {
            val raw=gateway.generateNote(ApprovedNote(draft.preview),approval.model,key)
            received=raw
            stage="map validation"
            val valid=validateResult(raw,draft,groundQuestions=true)
            stage="saving map"
            check(dao.finish(draft.sessionId,"SUCCEEDED",valid.formattedJson,valid.warnings.joinToString("\n").ifEmpty{null},null)==1)
        } catch(e:CancellationException) {
            withContext(NonCancellable){dao.finish(draft.sessionId,"INTERRUPTED",null,null,"Send interrupted. Delivery is uncertain; no automatic retry.")};throw e
        } catch(e:Exception) {
            val detail=when(e) {
                is GeminiFailure -> e.message
                is InvalidMap -> e.message
                is java.net.UnknownHostException -> "DNS_LOOKUP_FAILED: Could not resolve Google. Waiting for a usable connection."
                is java.net.SocketTimeoutException -> "Network timeout; delivery is uncertain."
                else -> if(stage=="map validation" && e.message=="Google changed a placeholder.") e.message else "${e.javaClass.simpleName}."
            }
            dao.finish(draft.sessionId,"FAILED",received,null,
                "Failed at $stage: $detail " + if(e is java.net.UnknownHostException && stage=="request") "No API request was sent. Queued notes can retry within the attempt limit." else if(received!=null) "Google returned a result; it is retained locally in Copy debug report. No automatic retry." else "Delivery to Google may have occurred. No automatic retry.")
        }
    }
}
