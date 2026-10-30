package com.hinz.ideamap.cleanup

import com.google.ai.edge.litertlm.*
import kotlinx.coroutines.*

/** All engine/conversation operations run on the service's single owner dispatcher. */
class LocalCleanupEngine(path:String,cache:String,contextTokens:Int=4096,preferGpu:Boolean=true):CleanupEngine {
    private val choice=CleanupBackend.create(preferGpu){gpu ->
        val candidate=Engine(EngineConfig(modelPath=path,backend=if(gpu)Backend.GPU() else Backend.CPU(threadCount=4),maxNumTokens=contextTokens,cacheDir=cache))
        try{candidate.initialize();candidate}catch(e:Throwable){try{candidate.close()}catch(_:Throwable){};throw e}
    }
    private val engine=choice.value
    val backend get()=choice.name
    val backendNote get()=choice.note
    override suspend fun clean(text:String,cancelled:()->Boolean):String = CleanupRules.validate(text,generate(text,cancelled))
    suspend fun generate(text:String,cancelled:()->Boolean,trace:(String)->Unit={},systemPrompt:String=CleanupPrompt.system):String {
        val config=ConversationConfig(systemInstruction=Contents.of(systemPrompt),
            samplerConfig=SamplerConfig(topK=1,topP=1.0,temperature=0.0),maxOutputToken=800,
            thinkingConfig=ThinkingConfig(enableThinking=false),extraContext=mapOf("enable_thinking" to false))
        engine.createConversation(config).use { conversation ->
            val done=CompletableDeferred<Unit>();val output=StringBuilder()
            conversation.sendMessageAsync(CleanupPrompt.user(text),object:MessageCallback {
                override fun onMessage(message:Message) { synchronized(output){val part=message.toString();output.append(part);trace("role=${message.role}; channels=${message.channels}; text="+org.json.JSONObject.quote(part))} }
                override fun onDone(){done.complete(Unit)}
                override fun onError(throwable:Throwable){done.completeExceptionally(throwable)}
            })
            val start=android.os.SystemClock.elapsedRealtime();var stopped=false
            while(!done.isCompleted) {
                if(!stopped && (cancelled() || android.os.SystemClock.elapsedRealtime()-start>120_000)) {stopped=true;conversation.cancelProcess()}
                delay(100)
            }
            try { done.await() } catch(_:Exception){ error(if(stopped) "Cleanup stopped or timed out. Raw transcript is kept." else "The local cleanup engine failed. Use raw transcript or retry.") }
            check(!stopped) { "Cleanup stopped or timed out. Raw transcript is kept." }
            return synchronized(output){output.toString()}
        }
    }
    override fun close()=engine.close()
}
