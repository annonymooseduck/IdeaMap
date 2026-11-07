package com.hinz.ideamap.queue

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.NonCancellable
import androidx.work.*
import com.hinz.ideamap.IdeaMapApp
import com.hinz.ideamap.redaction.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate
import java.util.UUID
import java.util.concurrent.TimeUnit

object QueuePolicy {
    const val MAX_ATTEMPTS=3
    fun retryable(error:String?)=error.orEmpty().startsWith("Failed at request: DNS_LOOKUP_FAILED:") || Regex("HTTP (429|5[0-9]{2})(?: |:)").containsMatchIn(error.orEmpty())
    fun delayMs(attempt:Int,error:String?):Long {
        val server=Regex("Retry-After: ([0-9]+) seconds").find(error.orEmpty())?.groupValues?.get(1)?.toLongOrNull()?:0
        return maxOf(60L shl (attempt-1).coerceIn(0,5),server.coerceAtMost(86400))*1000
    }
}
class MapQueue(private val app:IdeaMapApp) {
    private val work=WorkManager.getInstance(app)
    val prefs=app.getSharedPreferences("map-queue",Context.MODE_PRIVATE)
    fun limit()=prefs.getInt("limit",20).coerceIn(1,500)
    fun used():Int=if(prefs.getString("day",null)==LocalDate.now().toString())prefs.getInt("used",0) else 0
    suspend fun approve(a:PreviewApproval) {
        val row=checkNotNull(app.redactions.dao.get(a.sessionId))
        check(row.revision==a.revision && row.preview==a.text && row.state=="PREVIEW") { "Preview changed. Review again." }
        check(SelectedTranscript.text(app.repository.get(a.sessionId)?.rawTranscript,app.cleanup.get(a.sessionId))==row.source){"Transcript changed. Rebuild preview."}
        check(!app.geminiSettings.key().isNullOrBlank()){ "Save your API key first." }
        check(com.hinz.ideamap.gemini.GeminiClient.validModel(a.model))
        check(app.redactions.dao.enqueue(a.sessionId,a.revision,a.model)==1)
        schedule(a.sessionId,a.revision)
    }
    fun schedule(id:String,revision:String,delay:Long=0) {
        val request=OneTimeWorkRequestBuilder<MapWorker>().setInputData(workDataOf("id" to id,"revision" to revision))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setInitialDelay(delay,TimeUnit.MILLISECONDS).setBackoffCriteria(BackoffPolicy.EXPONENTIAL,60,TimeUnit.SECONDS).build()
        work.enqueueUniqueWork("map-$id-$revision",ExistingWorkPolicy.KEEP,request)
    }
    suspend fun recover(){for(row in app.redactions.dao.queued())schedule(row.sessionId,row.revision)}
    suspend fun cancel(row:RedactionDraft) {
        // Persist cancellation first: even a worker already dispatched must re-check the row.
        check(app.redactions.dao.cancelQueued(row.sessionId,row.revision,UUID.randomUUID().toString())==1){"Request already started; delivery cannot be cancelled."}
        work.cancelUniqueWork("map-${row.sessionId}-${row.revision}")
    }
    companion object {val lock=Mutex()}
}
private suspend fun stableInternet(context:Context):Boolean {
    val manager=context.getSystemService(ConnectivityManager::class.java)
    return awaitStableNetwork(callbackFlow {
        val callback=object:ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network:Network){trySend(null)}
            override fun onCapabilitiesChanged(network:Network,caps:NetworkCapabilities) {
                trySend(if(caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED))network.toString() else null)
            }
            override fun onLost(network:Network){trySend(null)}
        }
        manager.registerDefaultNetworkCallback(callback)
        awaitClose{manager.unregisterNetworkCallback(callback)}
    })
}
class MapWorker(context:Context,params:WorkerParameters):CoroutineWorker(context,params) {
    override suspend fun doWork():Result {
        val app=applicationContext as IdeaMapApp
        app.ready.await()
        return MapQueue.lock.withLock {
            val queue=MapQueue(app);val id=inputData.getString("id")?:return@withLock Result.success()
            val revision=inputData.getString("revision")?:return@withLock Result.success()
            val row=app.redactions.dao.get(id)?:return@withLock Result.success()
            if(row.state!="QUEUED" || row.revision!=revision)return@withLock Result.success()
            val p=queue.prefs;val now=System.currentTimeMillis()
            val attempts=p.getInt("attempt-$revision",0)
            if(attempts>=QueuePolicy.MAX_ATTEMPTS) {
                app.redactions.dao.cancelQueued(id,revision,UUID.randomUUID().toString())
                return@withLock Result.success()
            }
            val waitUntil=maxOf(p.getLong("next-$revision",0),p.getLong("last",0)+60_000)
            if(queue.used()>=queue.limit() || now<waitUntil)return@withLock Result.retry()
            // Wait before claiming SENDING: constraint loss here leaves approval queued.
            if(!stableInternet(app))return@withLock Result.retry()
            val current=app.redactions.dao.get(id)
            if(current?.state!="QUEUED" || current.revision!=revision)return@withLock Result.success()
            if(queue.used()>=queue.limit() || System.currentTimeMillis()<waitUntil)return@withLock Result.retry()
            // Reserve before transport: process death can overcount but cannot undercount calls.
            check(p.edit().putString("day",LocalDate.now().toString()).putInt("used",queue.used()+1)
                .putLong("last",System.currentTimeMillis()).putInt("attempt-$revision",attempts+1).commit())
            try {app.redactions.send(PreviewApproval(id,revision,row.preview,row.model),queued=true)}
            catch(e:kotlinx.coroutines.CancellationException){
                withContext(NonCancellable) {
                    val reason=if(android.os.Build.VERSION.SDK_INT>=31)stopReason else null
                    app.redactions.dao.explainInterrupted(id,revision,
                        "Send interrupted by Android. Worker stop reason: $reason" +
                        (if(android.os.Build.VERSION.SDK_INT>=31 && reason==WorkInfo.STOP_REASON_CONSTRAINT_CONNECTIVITY) " (network constraint lost)" else "") +
                        ". Delivery is uncertain; review before retrying.")
                }
                throw e
            }
            catch(_:Exception){
                app.redactions.dao.cancelQueued(id,revision,UUID.randomUUID().toString())
                return@withLock Result.success()
            }
            val result=app.redactions.dao.get(id)?:return@withLock Result.success()
            if(result.state=="FAILED" && QueuePolicy.retryable(result.error) && attempts+1<QueuePolicy.MAX_ATTEMPTS) {
                p.edit().putLong("next-$revision",System.currentTimeMillis()+QueuePolicy.delayMs(attempts+1,result.error)).commit()
                app.redactions.dao.requeue(id,revision,"Attempt ${attempts+1}/3 failed. Waiting to retry. ${result.error}")
                Result.retry()
            } else Result.success()
        }
    }
}
