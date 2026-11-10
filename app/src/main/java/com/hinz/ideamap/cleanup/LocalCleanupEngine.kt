package com.hinz.ideamap.cleanup

import com.google.ai.edge.litertlm.*
import kotlinx.coroutines.*

/** All engine/conversation operations run on the service's single owner dispatcher. */
class LocalCleanupEngine(path:String,cache:String,contextTokens:Int=4096,preferGpu:Boolean=true,
    private val freshEnginePerPrompt: Boolean = false):CleanupEngine {
    private val createEngine = { CleanupBackend.create(preferGpu){gpu ->
        val candidate=Engine(EngineConfig(modelPath=path,backend=if(gpu)Backend.GPU() else Backend.CPU(threadCount=4),maxNumTokens=contextTokens,cacheDir=cache))
        try{candidate.initialize();candidate}catch(e:Throwable){try{candidate.close()}catch(_:Throwable){};throw e}
    } }
    private val choice = createEngine()
    private var engine: Engine? = choice.value
    private var used = false
    val backend get()=choice.name
    val backendNote get()=choice.note
    override suspend fun clean(text:String,cancelled:()->Boolean):String = CleanupRules.validate(text,generate(text,cancelled))
    suspend fun generate(text:String,cancelled:()->Boolean,trace:(String)->Unit={},systemPrompt:String?=CleanupPrompt.system,userPrompt:String=CleanupPrompt.user(text),renderTrace:((String)->Unit)?=null):String {
        if (freshEnginePerPrompt && used) {
            close()
            check(!cancelled()) { "Local processing stopped." }
            engine = createEngine().value
        }
        used = true
        val engine = checkNotNull(engine)
        val config=ConversationConfig(systemInstruction=systemPrompt?.let{Contents.of(it)},
            samplerConfig=SamplerConfig(topK=1,topP=1.0,temperature=0.0),maxOutputToken=800,
            thinkingConfig=ThinkingConfig(enableThinking=false),extraContext=mapOf("enable_thinking" to false))
        // Separate inspection conversation: rendering cannot affect the generation conversation.
        if(renderTrace!=null)engine.createConversation(config).use { inspection ->
            @OptIn(ExperimentalApi::class)
            fun capture(label:String,render:()->String){
                try{renderTrace("$label (JSON escaped):\n"+org.json.JSONObject.quote(render()))}
                catch(e:Exception){renderTrace("$label unavailable: ${e.javaClass.simpleName}: ${e.message}")}
            }
            @OptIn(ExperimentalApi::class)
            fun inspect(){
                capture("Native rendered preface"){inspection.renderPrefaceIntoString()}
                capture("Native rendered first message"){inspection.renderMessageIntoString(Message.user(Contents.of(userPrompt)))}
            }
            inspect()
        }
        engine.createConversation(config).use { conversation ->
            val done=CompletableDeferred<Unit>();val output=StringBuilder()
            conversation.sendMessageAsync(userPrompt,object:MessageCallback {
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
    override fun close() {
        val current = engine
        engine = null
        current?.close()
    }
}
