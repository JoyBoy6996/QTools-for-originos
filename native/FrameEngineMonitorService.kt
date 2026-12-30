package com.qtools.originos

import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** User-enabled FGS renews the selected shell engine lease, also while UI is closed. */
class FrameEngineMonitorService:Service(){
    private val main=Handler(Looper.getMainLooper())
    private val worker=Executors.newSingleThreadScheduledExecutor()
    private val access by lazy{ToolsAccess(this,FrameEngineService::class.java,"frame_engine_v1"){IFrameEngineService.Stub.asInterface(it)}}
    private var started=false
    @Volatile private var destroyed=false
    @Volatile private var selected:Boolean?=null
    private val wakeups=FrameEngineWakeups()
    private var lastNotice="" // main-thread only
    private var latestStartId=0
    private val stopRequested=java.util.concurrent.atomic.AtomicBoolean(false)
    private var registered=false
    private val screenReceiver=object:BroadcastReceiver(){
        override fun onReceive(context:Context,intent:Intent){kick()}
    }
    override fun onBind(intent:Intent?):IBinder?=null
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int{
        try{
            latestStartId=startId
            if(intent?.action=="stop")stopRequested.set(true)
            if(!started){
                val notification=notice("Waiting for authorized graphics access")
                if(Build.VERSION.SDK_INT>=34)startForeground(NOTICE,notification,ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
                else startForeground(NOTICE,notification)
                started=true
                val filter=IntentFilter().apply{addAction(Intent.ACTION_SCREEN_OFF);addAction(Intent.ACTION_SCREEN_ON);addAction(Intent.ACTION_USER_PRESENT)}
                // Receiver registration is optional; periodic heartbeats still
                // run if a vendor rejects dynamic registration.
                registered=runCatching{
                    if(Build.VERSION.SDK_INT>=33)registerReceiver(screenReceiver,filter,Context.RECEIVER_NOT_EXPORTED)
                    else @Suppress("DEPRECATION") registerReceiver(screenReceiver,filter)
                }.isSuccess
                worker.scheduleWithFixedDelay({tick()},0,4,TimeUnit.SECONDS)
            }
            kick()
            return START_STICKY
        }catch(e:Exception){
            FrameEngineRuntime.waiting(e.message?:"Frame Interpolation & Super Resolution service unavailable")
            if(started){
                updateNotice("Frame Engine operation failed; retrying")
                kick()
                return START_STICKY
            }
            stopSelfResult(startId);return START_NOT_STICKY
        }
    }
    private fun kick(){
        if(!started||destroyed)return
        wakeups.signal()
        enqueueKick()
    }
    private fun enqueueKick(){
        if(destroyed||!wakeups.acquire())return
        try{worker.execute{
            try{
                while(!destroyed&&wakeups.consume())tick()
            }finally{
                wakeups.release()
                // Close the signal-vs-release race without losing the event.
                if(!destroyed&&wakeups.pending())enqueueKick()
            }
        }}catch(_:java.util.concurrent.RejectedExecutionException){wakeups.release()}
    }
    private fun notice(message:String):Notification{
        val mgr=getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        if(Build.VERSION.SDK_INT>=26)mgr.createNotificationChannel(NotificationChannel(CHANNEL,"Frame Interpolation & Super Resolution",NotificationManager.IMPORTANCE_LOW))
        val stop=PendingIntent.getService(this,71,Intent(this,FrameEngineMonitorService::class.java).setAction("stop"),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val open=packageManager.getLaunchIntentForPackage(packageName)?.let{PendingIntent.getActivity(this,72,it,PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)}
        val b=if(Build.VERSION.SDK_INT>=26)Notification.Builder(this,CHANNEL) else @Suppress("DEPRECATION") Notification.Builder(this)
        b.setSmallIcon(android.R.drawable.ic_media_play).setContentTitle("QTools · Frame Interpolation & Super Resolution").setContentText(message.take(100))
            .setOngoing(true).setOnlyAlertOnce(true).addAction(Notification.Action.Builder(android.R.drawable.ic_media_pause,"Stop",stop).build())
        if(Build.VERSION.SDK_INT>=31)b.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        if(open!=null)b.setContentIntent(open)
        return b.build()
    }
    private fun updateNotice(message:String){
        main.post{
            if(!destroyed&&started&&message!=lastNotice){
                runCatching{
                    (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(NOTICE,notice(message))
                    lastNotice=message
                }
            }
        }
    }
    private fun stopIfSettled(){
        main.post{
            runCatching{
                if(!destroyed&&!FrameEngineRuntime.config(this).enabled&&!FrameEngineRuntime.pending(this))
                    stopSelfResult(latestStartId)
            }
        }
    }
    private fun heartbeat(daemon:Boolean,cfg:FrameEngineConfig,interactive:Boolean):String=
        if(daemon)DaemonClient(this).call("frame.heartbeat",JSONObject().put("config",cfg.json().toString()).put("interactive",interactive),7000)
        else access.get().let{check(!destroyed){"Frame Interpolation & Super Resolution stopped"};it.heartbeat(cfg.json().toString(),interactive)}
    private fun tick(){
        if(destroyed)return
        try{
            if(stopRequested.getAndSet(false)){
                try{FrameEngineRuntime.stop(this)}
                catch(e:Exception){stopRequested.set(true);throw e}
                catch(e:LinkageError){stopRequested.set(true);throw e}
            }
            val cfg=FrameEngineRuntime.config(this)
            if(!cfg.enabled&&!FrameEngineRuntime.pending(this)){
                stopIfSettled()
                return
            }
            val daemon=DaemonProvider.selected(this)
            val previous=selected
            if(previous!=null&&previous!=daemon){
                // Do not silently fall back. Ask the former provider to stop;
                // the shared lock/lease protects against an unreachable former provider.
                runCatching{heartbeat(previous,cfg.copy(enabled=false),false)}
                if(!previous)access.disconnect()
            }
            selected=daemon
            val interactive=(getSystemService(POWER_SERVICE) as PowerManager).isInteractive&&
                !(getSystemService(KEYGUARD_SERVICE) as KeyguardManager).isKeyguardLocked
            check(!destroyed&&DaemonProvider.selected(this)==daemon){"Provider changed"}
            val raw=heartbeat(daemon,cfg,interactive)
            val s=JSONObject(raw)
            FrameEngineRuntime.publish(raw)
            updateNotice(s.optString("message").ifBlank{s.optString("state")})
            if(!cfg.enabled&&s.optBoolean("settled")&&s.optString("state")=="stopped"){
                FrameEngineRuntime.settled(this)
                stopIfSettled()
            }
        }catch(e:Exception){
            FrameEngineRuntime.waiting(e.message?:"Waiting for selected provider")
            updateNotice("Waiting for selected privilege provider")
        }catch(_:LinkageError){
            FrameEngineRuntime.waiting("Platform API unavailable")
            updateNotice("Platform API unavailable")
        }
    }
    override fun onDestroy(){
        destroyed=true
        if(registered)runCatching{unregisterReceiver(screenReceiver)}
        worker.shutdownNow()
        // The shell lease handles lost clients; do not wait on Binder on the main thread.
        if(selected==false)access.close()
        super.onDestroy()
    }
    private companion object{const val CHANNEL="qtools_frame_engine";const val NOTICE=4731}
}

