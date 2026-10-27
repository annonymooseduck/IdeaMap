package com.hinz.ideamap.cleanup

import java.io.Closeable
interface CleanupEngine:Closeable { suspend fun clean(text:String,cancelled:()->Boolean):String }
data class CleanupSection(val text:String,val warning:String?=null,val rejected:String?=null)
/** Only rejected model edits fall back; cancellation/runtime failures still stop the job. */
suspend fun cleanSection(engine:CleanupEngine,raw:String,cancelled:()->Boolean):CleanupSection = try {
    CleanupSection(engine.clean(raw,cancelled))
} catch(e:CleanupRejected) {
    CleanupSection(raw,e.message,e.candidate)
}
