package com.hinz.ideamap.cleanup

import android.app.*
import android.content.*
import android.content.pm.ServiceInfo
import android.os.*
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.hinz.ideamap.*
import com.hinz.ideamap.audio.*
import com.hinz.ideamap.stt.TranscriptionBus
import com.hinz.ideamap.models.*
import com.hinz.ideamap.probe.GgufRuntime
import com.hinz.ideamap.redaction.GgufPrivacy
import com.hinz.ideamap.data.TranscriptionStatus
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

data class CleanupState(val id:String?=null,val message:String?=null){val busy get()=id!=null}
object CleanupBus {val state=MutableStateFlow(CleanupState())}
class CleanupController(private val context:Context) {
    fun start(id:String,model:String,synthetic:Boolean=false,redaction:Boolean=false) {
        if(CleanupBus.state.value.busy || TranscriptionBus.state.value.busy || CaptureBus.state.value.phase!=CapturePhase.IDLE || DownloadBus.state.value.busy)return
        CleanupBus.state.value=CleanupState(id,"Loading cleanup model… Stop takes effect after model initialization.")
        try{ContextCompat.startForegroundService(context,Intent(context,CleanupService::class.java).putExtra("session",id).putExtra("model",model).putExtra("synthetic",synthetic).putExtra("redaction",redaction))}
        catch(_:Exception){CleanupBus.state.value=CleanupState(message="Cannot start local cleanup. Your transcript is kept.")}
    }
    fun stop(){context.startService(Intent(context,CleanupService::class.java).setAction("STOP"))}
}
class CleanupService:Service() {
    private val dispatcher=Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val scope=CoroutineScope(SupervisorJob()+dispatcher)
    private var job:Job?=null
    @Volatile private var stopped=false
    @Volatile private var destroyed=false
    private var finalized=false
    private var finalMessage:String?=null
    override fun onBind(intent:Intent?)=null
    override fun onCreate(){super.onCreate();getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel("cleanup","Local cleanup",NotificationManager.IMPORTANCE_LOW))}
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int {
        if(intent?.action=="STOP"){stopped=true;if(job==null)stopSelf();else CleanupBus.state.value=CleanupBus.state.value.copy(message="Stopping cleanup… Raw transcript is kept.");return START_NOT_STICKY}
        if(job!=null)return START_NOT_STICKY
        val id=intent?.getStringExtra("session")
        val candidates = if (intent?.getBooleanExtra("redaction",false)==true && !intent.getBooleanExtra("synthetic",false))
            ModelCatalog.privacy else ModelCatalog.cleanup
        val model=candidates.find{it.id==intent?.getStringExtra("model")}
        if(id==null || model==null || CaptureBus.state.value.phase!=CapturePhase.IDLE || TranscriptionBus.state.value.busy){finalMessage="Cannot start local cleanup. Try this recording again.";stopSelf();return START_NOT_STICKY}
        try {
            startForeground(5,notification("Loading cleanup model…"),if(Build.VERSION.SDK_INT>=35)ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING else ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            job=scope.launch{process(id,model,intent.getBooleanExtra("synthetic",false),intent.getBooleanExtra("redaction",false))}
        }catch(_:Exception){finalMessage="Cannot start cleanup service. Raw transcript is kept.";stopSelf()}
        return START_NOT_STICKY
    }
    private fun battery()=getSystemService(BatteryManager::class.java).getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY).takeIf{it in 0..100}
    private suspend fun process(id:String,model:LocalModel,synthetic:Boolean,redaction:Boolean){
        val app=application as IdeaMapApp;var result:CleanupResult?=null;var error:String?=null
        val started=SystemClock.elapsedRealtime()
        val lock=getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"IdeaMap:Cleanup").apply{setReferenceCounted(false)}
        val peak = AtomicLong()
        val monitor = scope.launch(Dispatchers.Default) {
            while (isActive) {
                val pss = Debug.getPss()
                peak.updateAndGet { maxOf(it, pss) }
                delay(1000)
            }
        }
        try {
            lock.acquire(10*60_000L);app.ready.await()
            if(synthetic){runSynthetic(model);return}
            if(redaction){runRedaction(id,model,lock);return}
            val session=checkNotNull(app.repository.get(id))
            check(session.transcriptionStatus==TranscriptionStatus.DONE){"Finish transcription before cleanup."}
            val raw=checkNotNull(session.rawTranscript)
            val sentenceTrial=getSharedPreferences("local-models",0).getBoolean("sentence-trial",false)
            val contextSectionLimit = if (model == ModelCatalog.large || model == ModelCatalog.gguf) 200 else 500
            val chunks=if(sentenceTrial)SentenceSections.split(raw) else CleanupRules.chunks(raw,contextSectionLimit)
            result=CleanupResult(id,"RUNNING",model.id,raw,totalChunks=chunks.size,batteryStart=battery(),backend="Not initialized",sectionMode=if(sentenceTrial)SentenceSections.mode else "Standard")
            app.cleanup.save(result)
            checkCleanupMemory(model, "cleanup")
            val (selectedEngine, backend, backendNote) = openCleanupEngine(app, model)
            selectedEngine.use { engine ->
                result=checkNotNull(result).copy(backend=backend,backendNote=backendNote)
                app.cleanup.save(checkNotNull(result))
                val text=mutableListOf<String>(); val warnings=mutableListOf<String>(); var edited=false
                for((index,chunk) in chunks.withIndex()){
                    check(!stopped){"Cleanup stopped. Raw transcript is kept."}
                    val message="Cleaning section ${index+1} of ${chunks.size} on this phone"
                    CleanupBus.state.value=CleanupState(id,message)
                    if(!destroyed)getSystemService(NotificationManager::class.java).notify(5,notification(message))
                    val section=cleanSection(engine,chunk){stopped}
                    text+=CleanupAssembly.section(chunk,section.text)
                    edited=edited || section.text!=chunk
                    if(section.warning!=null)warnings+="Section ${index+1}: ${section.warning} Original text kept."
                    if(section.rejected!=null)result=checkNotNull(result).copy(rejectedPreview=listOfNotNull(result?.rejectedPreview,"Section ${index+1} — original:\n$chunk\n\nRejected Qwen output (not used):\n${section.rejected}").joinToString("\n\n---\n\n"))
                    result=checkNotNull(result).copy(cleanText=if(index==chunks.lastIndex && !edited)raw else text.joinToString(""),reviewNotes=warnings.takeIf{it.isNotEmpty()}?.joinToString("\n"),completedChunks=index+1,elapsedMs=SystemClock.elapsedRealtime()-started,memoryKb=peak.get(),batteryEnd=battery())
                    app.cleanup.save(checkNotNull(result));lock.acquire(10*60_000L)
                }
            }
            check(!stopped){"Cleanup stopped. Raw transcript is kept."}
            result=checkNotNull(result).copy(status=if(result?.reviewNotes==null)"DONE" else "REVIEW")
        }catch(e:Exception){error=if(e is com.google.ai.edge.litertlm.LiteRtLmJniException) "Local cleanup failed. Try a smaller model or use raw transcript." else e.message?:"Cleanup failed. Raw transcript is kept."}
        catch(_:OutOfMemoryError){error="Not enough memory. Use raw transcript or choose a smaller model."}
        catch(_:LinkageError){error="This phone could not load the cleanup runtime. Raw transcript is kept."}
        finally{
            monitor.cancelAndJoin()
            if(redaction && error!=null)try{app.redactions.dao.scanFailed(id,"Local name scan failed: ${error?.take(400)} Prepare the preview again. Nothing was sent.")}catch(_:Exception){}

            if(synthetic)try{saveDiagnostic(diagnosticText+"\nRun status: ${if(error==null) "COMPLETED" else if(stopped) "STOPPED" else "FAILED"}\nError: ${error ?: "none"}\nTotal elapsed: ${SystemClock.elapsedRealtime()-started} ms; highest sampled app PSS: ${peak.get()/1024} MB")}catch(_:Exception){error="Could not save synthetic test report."}
            try{result?.let{app.cleanup.save(it.copy(status=if(error!=null)if(stopped)"CANCELLED" else "FAILED" else it.status,error=error,elapsedMs=SystemClock.elapsedRealtime()-started,memoryKb=peak.get(),batteryEnd=battery()))}}
            catch(_:Exception){error="Could not save cleanup status. Reopen the app; raw transcript is kept."}
            if(lock.isHeld)lock.release()
            withContext(Dispatchers.Main) {
                finalized = true
                finalMessage = error
                if (destroyed) CleanupBus.state.value = CleanupState(message = finalMessage)
                else {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }
            dispatcher.close()
        }
    }
    private data class ActiveCleanupEngine(val engine: CleanupEngine, val backend: String, val note: String?)

    private suspend fun openCleanupEngine(app: IdeaMapApp, model: LocalModel): ActiveCleanupEngine {
        val preferGpu = getSharedPreferences("local-models", MODE_PRIVATE).getBoolean("gpu", true)
        val cancelled = { stopped }
        val engine = if (model == ModelCatalog.gguf) {
            // The native session owns another reference to this descriptor until it releases the model.
            GgufPrivacy.openVerified(app, cancelled).use {
                GgufCleanupEngine(GgufRuntime.open(it.fd, preferGpu, cancelled))
            }
        } else {
            val path = app.models.verify(model)
            check(!stopped) { "Cleanup stopped. Raw transcript is kept." }
            LocalCleanupEngine(File(path, "model.litertlm").absolutePath, cacheDir.absolutePath,
                if (model == ModelCatalog.large) 2048 else 4096, preferGpu)
        }
        return when (engine) {
            is GgufCleanupEngine -> ActiveCleanupEngine(engine, engine.backend, engine.backendNote)
            is LocalCleanupEngine -> ActiveCleanupEngine(engine, engine.backend, engine.backendNote)
            else -> error("Unknown cleanup runtime.")
        }
    }

    private fun checkCleanupMemory(model:LocalModel, operation:String) {
        val memory=ActivityManager.MemoryInfo()
        getSystemService(ActivityManager::class.java).getMemoryInfo(memory)
        val required=CleanupMemoryPolicy.requiredBytes(
            model.minimumRam, model == ModelCatalog.large, Build.MODEL, memory.totalMem,
            isGguf = model == ModelCatalog.gguf)
        val reason=CleanupMemoryPolicy.failure(memory.lowMemory, memory.availMem, required)
        check(reason==null) { "Cannot start $operation. $reason Choose a smaller model or retry when memory is available." }
    }
    private suspend fun runRedaction(id:String,model:LocalModel,lock:PowerManager.WakeLock) {
        val app=application as IdeaMapApp
        val draft=app.redactions.begin(id,model.id)
        checkCleanupMemory(model, "name scan")
        if (model == ModelCatalog.gguf) {
            val entities = GgufPrivacy.scan(app, draft.preview, { stopped }) { message ->
                CleanupBus.state.value = CleanupState(id, message)
                if (!destroyed) getSystemService(NotificationManager::class.java).notify(5, notification(message))
                lock.acquire(10*60_000L)
            }
            check(!stopped) { "Name scan stopped. Nothing was sent." }
            app.redactions.complete(draft, entities)
            return
        }
        val path=app.models.verify(model)
        val entities=mutableListOf<com.hinz.ideamap.redaction.EntityMention>()
        check(!stopped)
        LocalCleanupEngine(File(path,"model.litertlm").absolutePath, cacheDir.absolutePath,
                if (model == ModelCatalog.large) 2048 else 4096,
                preferGpu = getSharedPreferences("local-models",0).getBoolean("gpu",true)).use { engine ->
            entities += com.hinz.ideamap.redaction.LocalNameScan.run(draft.preview, cancelled={stopped}, progress={ message ->
                CleanupBus.state.value=CleanupState(id,message)
                if(!destroyed)getSystemService(NotificationManager::class.java).notify(5,notification(message))
                lock.acquire(10*60_000L)
            }) { chunk, repair ->
                val prompt = (if(repair) com.hinz.ideamap.redaction.LocalNameScan.repairInstruction + "\n\n" else "") + "Transcript data:\n" + chunk
                engine.generate(chunk,{stopped},systemPrompt=com.hinz.ideamap.redaction.RedactionRules.nerPrompt,userPrompt=prompt)
            }
        }
        check(!stopped)
        app.redactions.complete(draft,entities)
    }
    private var diagnosticText=""
    private fun saveDiagnostic(text:String){
        diagnosticText=text
        val file=android.util.AtomicFile(File(noBackupFilesDir,"cleanup-synthetic.txt"))
        val stream=file.startWrite()
        try{stream.write(text.toByteArray(Charsets.UTF_8));file.finishWrite(stream)}catch(e:Exception){file.failWrite(stream);throw e}
    }
    private suspend fun runSynthetic(model:LocalModel){
        val app=application as IdeaMapApp
        val version=packageManager.getPackageInfo(packageName,0).versionName
        val gguf = model == ModelCatalog.gguf
        val runtimeInfo = if (gguf) "GGUF, max output tokens: 512" else "LiteRT-LM 0.18.1, max output tokens: 800"
        val renderingInfo = if (gguf) "GGUF sends the rendered prompt shown below directly to the tokenizer."
            else "Native rendering uses a separate inspection conversation. Generation uses a fresh conversation with identical configuration. Rendering errors are reported and do not skip generation."
        saveDiagnostic("IdeaMap prompt delivery test - $version\nDevice: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}\nModel: ${model.id}, $runtimeInfo, thinking disabled\nSuite: ${PromptDeliveryDiagnostic.suite}\nRun started: ${java.time.Instant.now()}\nRUNNING\n$renderingInfo\n")
        checkCleanupMemory(model, "synthetic cleanup test")
        val (selectedEngine, backend, backendNote) = openCleanupEngine(app, model)
        selectedEngine.use { engine ->
            saveDiagnostic(diagnosticText+"\nActual backend: $backend\nBackend note: ${backendNote ?: "none"}\n")
            for((index,probe) in PromptDeliveryDiagnostic.probes.withIndex()){
                check(!stopped){"Synthetic test stopped."}
                val message="Prompt delivery test ${index+1}/${PromptDeliveryDiagnostic.probes.size}"
                CleanupBus.state.value=CleanupState("synthetic",message)
                if(!destroyed)getSystemService(NotificationManager::class.java).notify(5,notification(message))
                saveDiagnostic(diagnosticText+"\n=== ${probe.name} ===\nSystem: ${probe.system ?: "<absent>"}\nUser: ${probe.user}\nExpected: ${probe.expected}\n")
                val trace=StringBuilder();val start=SystemClock.elapsedRealtime()
                val response = try {
                    when (engine) {
                        is GgufCleanupEngine -> {
                            val rendered = GgufCleanupEngine.prompt(probe.system, probe.user)
                            saveDiagnostic(diagnosticText+"Rendered prompt (JSON escaped):\n"+org.json.JSONObject.quote(rendered)+"\n")
                            engine.generateSynthetic(probe.system, probe.user) { stopped }
                        }
                        is LocalCleanupEngine -> engine.generate(
                            probe.cleanupInput ?: "", { stopped }, trace = { trace.appendLine(it) },
                            systemPrompt = probe.system, userPrompt = probe.user,
                            renderTrace = { saveDiagnostic(diagnosticText+it+"\n") },
                        )
                        else -> error("Unknown cleanup runtime.")
                    }
                }
                catch(e:Exception){saveDiagnostic(diagnosticText+"Callback fragments before failure:\n$trace");throw e}
                saveDiagnostic(diagnosticText+"Elapsed including inspection: ${SystemClock.elapsedRealtime()-start} ms\nRaw response (JSON escaped):\n${org.json.JSONObject.quote(response)}\nCallback fragments:\n$trace\nExpected match: ${PromptDeliveryDiagnostic.matches(probe,response)}\n")
                probe.cleanupInput?.let{saveDiagnostic(diagnosticText+CleanupDiagnostic.evaluate(it,response)+"\n")}
            }

        }
    }
    private fun notification(message:String):Notification {
        val open=PendingIntent.getActivity(this,50,Intent(this,MainActivity::class.java),PendingIntent.FLAG_IMMUTABLE)
        val stop=PendingIntent.getService(this,51,Intent(this,javaClass).setAction("STOP"),PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this,"cleanup").setSmallIcon(R.drawable.ic_mic).setContentTitle("Local transcript cleanup").setContentText(message)
            .setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true).addAction(0,"Stop",stop).build()
    }
    override fun onTimeout(startId:Int,fgsType:Int){stopped=true;stopForeground(STOP_FOREGROUND_REMOVE);stopSelf()}
    override fun onDestroy() {
        destroyed = true
        stopped = true
        // Only release the next local job after this service has stopped.
        if (finalized || job == null) CleanupBus.state.value = CleanupState(message = finalMessage)
        if (job == null) dispatcher.close()
        super.onDestroy()
    }
}
