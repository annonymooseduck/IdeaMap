package com.hinz.ideamap.cleanup

import com.hinz.ideamap.data.Session

object DebugReport {
    fun build(session:Session,cleanup:CleanupResult?,version:String,device:String,redaction:com.hinz.ideamap.redaction.RedactionDraft?=null):String=buildString {
        appendLine("IdeaMap debug report · $version")
        appendLine("Device: $device")
        appendLine("Recording duration: ${session.durationMs} ms; ${session.sampleRate} Hz; ${session.channels} channel(s)")
        appendLine("Recording state: ${session.status}; error: ${session.errorMessage ?: "none"}")
        appendLine("STT: ${session.transcriptionModel ?: "not run"}; ${session.transcriptionStatus}; CPU")
        appendLine("STT elapsed: ${session.transcriptionMs} ms; highest sampled app PSS: ${session.transcriptionMemoryKb/1024} MB")
        appendLine("STT battery (coarse): ${session.transcriptionBatteryStart ?: "unknown"}% → ${session.transcriptionBatteryEnd ?: "unknown"}%")
        appendLine("STT error: ${session.transcriptionError ?: "none"}")
        appendLine("\n=== RAW TRANSCRIPT ===\n${session.rawTranscript ?: "(not available)"}")
        if(redaction!=null) {
            appendLine("\n=== REDACTION / APPROVED SEND ===")
            appendLine("State: ${redaction.state}; local scan model: ${redaction.scanModel}; Gemini model: ${redaction.model.ifBlank { "not sent" }}")
            appendLine("Send attempt recorded: ${redaction.attemptedAt!=null}; error: ${redaction.error ?: "none"}")
            if(redaction.state=="FAILED" && redaction.resultJson!=null)appendLine("Rejected Google result (not rendered):\n${redaction.resultJson}")
            appendLine("Outgoing preview:\n${redaction.preview}")
            appendLine("Local replacement key omitted from this section.")
        }
        if(cleanup==null){appendLine("\nCleanup: not run");return@buildString}
        appendLine("\n=== CLEANUP ===")
        appendLine("Model: ${cleanup.model}; backend: ${cleanup.backend}; state: ${cleanup.status}")
        appendLine("Section mode: ${cleanup.sectionMode}")
        appendLine("Backend note: ${cleanup.backendNote ?: "none"}")
        appendLine("Sections: ${cleanup.completedChunks}/${cleanup.totalChunks}; elapsed: ${cleanup.elapsedMs} ms")
        appendLine("Highest sampled app PSS: ${cleanup.memoryKb/1024} MB; battery (coarse): ${cleanup.batteryStart ?: "unknown"}% → ${cleanup.batteryEnd ?: "unknown"}%")
        appendLine("Error: ${cleanup.error ?: "none"}")
        appendLine("\n=== SECTION WARNINGS ===\n${cleanup.reviewNotes ?: "none"}")
        appendLine("\n=== CLEANUP INPUT ===\n${cleanup.input}")
        appendLine("\n=== CLEANUP RESULT / SAVED DRAFT ===\n${cleanup.cleanText}")
        appendLine("\n=== SAVED REJECTED OUTPUT ===\n${cleanup.rejectedPreview ?: "none"}")
        appendLine("\nOlder runs may contain only the first rejected output, limited to 4,000 characters. New runs on 0.5.3 retain every rejected section. Audio is not included.")
    }
    /** Keep clipboard transactions bounded without losing characters, including surrogate pairs. */
    fun parts(text:String,limit:Int=100_000):List<String> {
        require(limit>=2)
        val parts=mutableListOf<String>();var start=0
        while(start<text.length){var end=minOf(start+limit,text.length);if(end<text.length && Character.isHighSurrogate(text[end-1]))end--;parts+=text.substring(start,end);start=end}
        return parts.ifEmpty{listOf("")}
    }
}
