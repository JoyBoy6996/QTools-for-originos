package com.qtools.originos

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Process
import android.os.Bundle
import android.os.Looper
import java.util.concurrent.atomic.AtomicBoolean
import org.json.JSONObject

/** App-private desired state. The shell journal is separate and survives app process death. */
internal object FrameEngineRuntime {
    private fun prefs(c:Context)=c.getSharedPreferences("qtools_frame_engine",Context.MODE_PRIVATE)
    @Volatile private var live=JSONObject().put("state","stopped").put("message","").put("settled",true).toString()
    fun config(c:Context):FrameEngineConfig=if(QpeProcess.isEngine(c))localConfig(c)
        else FrameEngineConfig.parse(QpeProcess.call(c,"frame.config").getString("value")!!)
    @Synchronized private fun localConfig(c:Context):FrameEngineConfig=
        prefs(c).getString("config",null)?.let(FrameEngineConfig::parse)?:FrameEngineConfig()
    fun pending(c:Context):Boolean=if(QpeProcess.isEngine(c))prefs(c).getBoolean("pending",false)
        else QpeProcess.call(c,"frame.config").getBoolean("pending")
    fun save(c:Context,cfg:FrameEngineConfig){
        if(QpeProcess.isEngine(c))localSave(c,cfg)
        else QpeProcess.call(c,"frame.save",Bundle().apply{putString("config",cfg.json().toString())})
    }
    @Synchronized private fun localSave(c:Context,cfg:FrameEngineConfig){
        check(Process.myUid()/100000==0){"Only Android owner profile is supported"}
        check(prefs(c).edit().putString("config",cfg.json().toString())
            .putBoolean("pending",cfg.enabled||pending(c)).commit()){"Could not save Frame Interpolation & Super Resolution configuration"}
    }
    fun edit(c:Context,transform:(FrameEngineConfig)->FrameEngineConfig){
        val old=config(c);val next=transform(old)
        if(QpeProcess.isEngine(c))compareAndSave(c,old,next)
        else QpeProcess.call(c,"frame.edit",Bundle().apply{
            putString("expected",old.json().toString());putString("config",next.json().toString())
        })
    }
    @Synchronized fun compareAndSave(c:Context,old:FrameEngineConfig,next:FrameEngineConfig){
        check(QpeProcess.isEngine(c)&&localConfig(c)==old){"Configuration changed; refresh and retry"}
        localSave(c,next)
    }
    fun stop(c:Context){
        if(QpeProcess.isEngine(c))localStop(c) else QpeProcess.call(c,"frame.stop")
    }
    @Synchronized private fun localStop(c:Context){localSave(c,localConfig(c).copy(enabled=false))}
    @Synchronized fun settled(c:Context){
        if(!config(c).enabled)check(prefs(c).edit().putBoolean("pending",false).commit()){"Could not clear recovery marker"}
    }
    fun publish(raw:String){live=raw}
    fun waiting(message:String){publish(JSONObject().put("state","waiting").put("message",message.take(300)).put("settled",false).toString())}
    fun state(c:Context):String{
        if(!QpeProcess.isEngine(c))return QpeProcess.call(c,"frame.state").getString("value")!!
        val cfg=config(c);val pending=pending(c)
        val notifications=runCatching{
            val manager=c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.areNotificationsEnabled()&&
                (Build.VERSION.SDK_INT<26||manager.getNotificationChannel("qtools_frame_engine")?.importance!=NotificationManager.IMPORTANCE_NONE)
        }.getOrNull()
        return JSONObject().put("config",cfg.json()).put("pending",pending)
            .put("notificationsAllowed",notifications?:JSONObject.NULL)
            .put("provider",if(DaemonProvider.selected(c))"daemon" else "shizuku")
            .put("status",JSONObject(live)).toString()
    }
    private val ensureWorker=java.util.concurrent.ThreadPoolExecutor(1,1,15,java.util.concurrent.TimeUnit.SECONDS,
        java.util.concurrent.ArrayBlockingQueue<Runnable>(1)){r->Thread(r,"qpe-frame-resume").apply{isDaemon=true}}.apply{allowCoreThreadTimeOut(true)}
    private val ensurePending=AtomicBoolean(false)
    private fun startMonitor(c:Context){
        val i=Intent(c,FrameEngineMonitorService::class.java)
        if(Build.VERSION.SDK_INT>=26)c.startForegroundService(i) else c.startService(i)
    }
    /** Start from the visible app's context when possible instead of depending
     * on the remote state-provider process to initiate a foreground service. */
    private fun ensureFromApp(c:Context){
        val state=QpeProcess.call(c,"frame.config")
        val cfg=FrameEngineConfig.parse(requireNotNull(state.getString("value")))
        if(!cfg.enabled&&!state.getBoolean("pending"))return
        if(Build.VERSION.SDK_INT<31){QpeProcess.call(c,"frame.ensure");return}
        try{startMonitor(c)}catch(_:Exception){QpeProcess.call(c,"frame.ensure")}
    }
    fun ensure(c:Context){
        if(!QpeProcess.isEngine(c)){
            if(Looper.myLooper()==Looper.getMainLooper()){
                if(ensurePending.compareAndSet(false,true)){
                    try{ensureWorker.execute{try{ensureFromApp(c.applicationContext)}catch(_:Exception){}finally{ensurePending.set(false)}}}
                    catch(_:Exception){ensurePending.set(false)}
                }
            }else ensureFromApp(c)
            return
        }
        if(!config(c).enabled&&!pending(c))return
        if(Build.VERSION.SDK_INT<31){waiting("Frame Interpolation & Super Resolution requires Android 12 or newer");return}
        try{startMonitor(c)}
        catch(e:Exception){waiting("Open Frame Interpolation & Super Resolution to resume: "+(e.message?:e.javaClass.simpleName))}
    }
    @Synchronized fun onBoot(c:Context){
        val cfg=config(c)
        if(!cfg.boot&&cfg.enabled)save(c,cfg.copy(enabled=false))
        ensure(c)
    }
}

