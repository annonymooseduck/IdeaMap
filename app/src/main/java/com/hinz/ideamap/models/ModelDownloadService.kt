package com.hinz.ideamap.models

import android.app.*
import android.content.Intent
import android.content.pm.ServiceInfo
import androidx.core.app.NotificationCompat
import com.hinz.ideamap.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

data class DownloadState(val id: String? = null, val bytes: Long = 0, val message: String? = null) { val busy get() = id != null }
object DownloadBus { val state = MutableStateFlow(DownloadState()) }
class ModelDownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob()+Dispatchers.IO)
    private var job: Job? = null
    @Volatile private var stopped = false
    private val client = OkHttpClient.Builder().connectTimeout(30,TimeUnit.SECONDS).readTimeout(30,TimeUnit.SECONDS)
        .followSslRedirects(false).retryOnConnectionFailure(false).build()
    override fun onBind(intent: Intent?) = null
    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel("models","Model downloads",NotificationManager.IMPORTANCE_LOW))
    }
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if(intent?.action == "STOP") { stopped=true; client.dispatcher.cancelAll(); if(job==null) stopSelf(); return START_NOT_STICKY }
        if(job!=null) return START_NOT_STICKY
        val model=ModelCatalog.all.find { it.id==intent?.getStringExtra("model") } ?: run { stopSelf(); return START_NOT_STICKY }
        try {
            startForeground(4, notification(model,0),ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            job=scope.launch {
                var message="${model.label} is ready offline."
                try {
                    var last=0L
                    (application as IdeaMapApp).models.install(model,client,{stopped}) { bytes ->
                        DownloadBus.state.value=DownloadState(model.id,bytes)
                        val now=android.os.SystemClock.elapsedRealtime()
                        if(now-last>1000 && !stopped){last=now;getSystemService(NotificationManager::class.java).notify(4,notification(model,bytes))}
                    }
                } catch(e:Exception) { message=if(stopped) "Download stopped. Retry from Local models; verified files are kept." else if(e is IllegalStateException) e.message ?: "Model validation failed. Retry download." else "Download failed. Check internet and free storage, then retry. No incomplete model will be used." }
                finally { withContext(Dispatchers.Main) { DownloadBus.state.value=DownloadState(message=message); stopForeground(STOP_FOREGROUND_REMOVE); stopSelf() } }
            }
        } catch(_:Exception) { DownloadBus.state.value=DownloadState(message="Cannot start model download. Reopen the app and retry."); stopSelf() }
        return START_NOT_STICKY
    }
    private fun notification(model: LocalModel, bytes: Long): Notification {
        val stop=PendingIntent.getService(this,40,Intent(this,javaClass).setAction("STOP"),PendingIntent.FLAG_IMMUTABLE)
        val open=PendingIntent.getActivity(this,41,Intent(this,MainActivity::class.java),PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this,"models").setSmallIcon(R.drawable.ic_mic).setContentTitle("Downloading ${model.label}")
            .setContentText("${bytes/1_000_000} / ${model.bytes/1_000_000} MB").setProgress(100,(bytes*100/model.bytes).toInt(),false)
            .setContentIntent(open).setOnlyAlertOnce(true).setOngoing(true).addAction(0,"Cancel",stop).build()
    }
    override fun onTimeout(startId:Int,fgsType:Int){stopped=true;client.dispatcher.cancelAll();stopForeground(STOP_FOREGROUND_REMOVE);stopSelf()}
    override fun onDestroy(){stopped=true;client.dispatcher.cancelAll();super.onDestroy()}
}
