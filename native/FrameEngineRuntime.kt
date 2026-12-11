package com.qtools.originos

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Process
import org.json.JSONObject

/** App-private desired state. The shell journal is separate and survives app process death. */
internal object FrameEngineRuntime {
    private fun prefs(c:Context)=c.getSharedPreferences("qtools_frame_engine",Context.MODE_PRIVATE)
    @Volatile private var live=JSONObject().put("state","stopped").put("message","").put("settled",true).toString()
    @Synchronized fun config(c:Context):FrameEngineConfig=
        prefs(c).getString("config",null)?.let(FrameEngineConfig::parse)?:FrameEngineConfig()
    @Synchronized fun pending(c:Context)=prefs(c).getBoolean("pending",false)
    @Synchronized fun save(c:Context,cfg:FrameEngineConfig){
        check(Process.myUid()/100000==0){"Only Android owner profile is supported"}
        check(prefs(c).edit().putString("config",cfg.json().toString())
            .putBoolean("pending",cfg.enabled||pending(c)).commit()){"Could not save Frame Interpolation & Super Resolution configuration"}
    }
    @Synchronized fun edit(c:Context,transform:(FrameEngineConfig)->FrameEngineConfig){
        save(c,transform(config(c)))
    }
    @Synchronized fun stop(c:Context){save(c,config(c).copy(enabled=false))}
    @Synchronized fun settled(c:Context){
        if(!config(c).enabled)check(prefs(c).edit().putBoolean("pending",false).commit()){"Could not clear recovery marker"}
    }
    fun publish(raw:String){live=raw}
    fun waiting(message:String){publish(JSONObject().put("state","waiting").put("message",message.take(300)).put("settled",false).toString())}
    fun state(c:Context):String{
        val cfg=config(c);val pending=pending(c)
        return JSONObject().put("config",cfg.json()).put("pending",pending)
            .put("provider",if(DaemonProvider.selected(c))"daemon" else "shizuku")
            .put("status",JSONObject(live)).toString()
    }
    fun ensure(c:Context){
        if(!config(c).enabled&&!pending(c))return
        if(Build.VERSION.SDK_INT<31){waiting("Frame Interpolation & Super Resolution requires Android 12 or newer");return}
        try{
            val i=Intent(c,FrameEngineMonitorService::class.java)
            if(Build.VERSION.SDK_INT>=26)c.startForegroundService(i) else c.startService(i)
        }catch(e:Exception){waiting("Open Frame Interpolation & Super Resolution to resume: "+(e.message?:e.javaClass.simpleName))}
    }
    @Synchronized fun onBoot(c:Context){
        val cfg=config(c)
        if(!cfg.boot&&cfg.enabled)save(c,cfg.copy(enabled=false))
        ensure(c)
    }
}
