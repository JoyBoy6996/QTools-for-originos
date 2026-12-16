package com.qtools.originos

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import com.facebook.react.bridge.BaseActivityEventListener
import com.facebook.react.modules.core.DeviceEventManagerModule
import android.content.pm.ApplicationInfo
import android.os.Process
import android.os.SystemClock
import com.facebook.react.bridge.Promise
import com.facebook.react.bridge.ReactApplicationContext
import com.facebook.react.bridge.ReactContextBaseJavaModule
import com.facebook.react.bridge.ReactMethod
import com.facebook.react.common.LifecycleState
import org.json.JSONObject
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** A tool-owned worker: never block React rendering, FPS checkpoints or hardware sampling. */
class RamMonitorModule(private val react:ReactApplicationContext):ReactContextBaseJavaModule(react){
    override fun getName()="QToolsRamMonitor"
    private val worker=Executors.newSingleThreadExecutor()
    private val access=ToolsAccess(react,RamMonitorService::class.java,"ram_monitor_v1"){IRamMonitorService.Stub.asInterface(it)}
    private val busy=AtomicBoolean(false)
    private val releaseQueued=AtomicBoolean(false)
    @Volatile private var closed=false
    private var appsAt:Long?=null
    private var apps:Map<String,ApplicationInfo> = emptyMap()
    private var labels=HashMap<String,String>()
    private val main=Handler(Looper.getMainLooper())
    private val events=object:BaseActivityEventListener(){
        override fun onNewIntent(intent:Intent){
            if(intent.getBooleanExtra(RamBoostTileService.EXTRA,false))runCatching{
                react.getJSModule(DeviceEventManagerModule.RCTDeviceEventEmitter::class.java).emit("qtools.openRamBoost",null)
            }
        }
    }
    override fun initialize(){super.initialize();react.addActivityEventListener(events)}
    @ReactMethod fun consumeOpenRamBoost(p:Promise){
        main.post{
            val intent=currentActivity?.intent
            val open=intent?.getBooleanExtra(RamBoostTileService.EXTRA,false)==true
            intent?.removeExtra(RamBoostTileService.EXTRA)
            p.resolve(open)
        }
    }
    private fun memory():JSONObject{
        val am=react.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val m=ActivityManager.MemoryInfo()
        am.getMemoryInfo(m)
        check(m.totalMem>0&&m.availMem in 0L..m.totalMem){"Memory statistics unavailable"}
        return JSONObject().put("totalBytes",m.totalMem).put("availableBytes",m.availMem)
    }
    @ReactMethod fun summary(p:Promise){
        try{check(!closed);p.resolve(memory().toString())}catch(e:Exception){p.reject("RAM_SUMMARY",e)}
    }
    private fun foreground(){
        check(!closed&&react.lifecycleState==LifecycleState.RESUMED&&currentActivity!=null){"Open RAM Monitor in the foreground"}
    }
    private fun idleMonitor(){
        check(!QpeProcess.call(react,"monitor.active").getBoolean("active")){"Stop FPS monitoring before using RAM tools"}
    }
    private fun submit(p:Promise,work:()->String){
        if(closed){p.reject("CLOSED","RAM Monitor closed");return}
        if(!busy.compareAndSet(false,true)){p.reject("BUSY","RAM operation in progress");return}
        try{DaemonProvider.beginGame()}catch(e:Exception){busy.set(false);p.reject("BUSY",e);return}
        try{worker.execute{
            var value:String?=null
            var failure:Exception?=null
            try{
                foreground()
                check(Process.myUid()/100000==0){"Android owner profile required"}
                DaemonProvider.checkMonitorStart(react)
                idleMonitor()
                value=work()
            }catch(e:Exception){failure=e}
            finally{try{access.idleAfter()}finally{try{DaemonProvider.endGame()}finally{busy.set(false)}}}
            if(failure!=null)p.reject("RAM_MONITOR",failure)else p.resolve(value)
        }}catch(e:Exception){DaemonProvider.endGame();busy.set(false);p.reject("RAM_MONITOR",e)}
    }
    private fun decorate(raw:String):String{
        val data=JSONObject(raw)
        val rows=data.getJSONArray("rows")
        val now=SystemClock.elapsedRealtime()
        val prior=appsAt
        if(prior==null||now-prior>=60000L){
            // If package inventory is unavailable, keep displaying the raw process rows.
            apps=try{
                @Suppress("DEPRECATION")
                react.packageManager.getInstalledApplications(0).associateBy{it.packageName}
            }catch(_:Exception){emptyMap()}
            appsAt=now
            labels.clear()
        }
        val byUid=apps.values.groupBy{it.uid}
        for(i in 0 until rows.length()){
            val row=rows.getJSONObject(i)
            val uid=row.optInt("uid",-1)
            val name=row.getString("name")
            val exact=apps[name.substringBefore(':')]?.takeIf{it.uid==uid}
            // Shared UIDs are ambiguous unless the process name identifies the package.
            val info=exact?:if(uid>=Process.FIRST_APPLICATION_UID)byUid[uid]?.singleOrNull()else null
            if(info!=null){
                val pkg=info.packageName
                val label=labels.getOrPut(pkg){try{info.loadLabel(react.packageManager).toString().ifBlank{pkg}}catch(_:Exception){pkg}}
                row.put("packageName",pkg).put("label",label)
                    .put("system",info.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)!=0)
            }else{
                row.put("packageName",JSONObject.NULL).put("label",name)
                    .put("system",true)
            }
        }
        return data.toString()
    }
    @ReactMethod fun processes(p:Promise)=submit(p){
        val domain=DaemonProvider.selected(react)
        val raw=if(domain)DaemonClient(react).call("ram.processes")else access.get().processes()
        JSONObject(decorate(raw)).put("provider",if(domain)"daemon" else "shizuku").toString()
    }
    @ReactMethod fun quickBoost(consent:Boolean,p:Promise)=submit(p){
        check(consent){"Quick Boost requires explicit consent"}
        foreground();idleMonitor()
        val domain=DaemonProvider.selected(react)
        val before=memory().getLong("availableBytes")
        val accepted=if(domain)DaemonClient(react).call("ram.boost")else access.get().boost()
        check(accepted=="Accepted"){"Unexpected Quick Boost response; refresh to review outcome"}
        Thread.sleep(750)
        val after=memory().getLong("availableBytes")
        val result=JSONObject().put("beforeBytes",before).put("afterBytes",after).put("status","accepted").put("message","Android-managed cleanup requested")
        result.toString()
    }
    /** Release tool-owned package objects on the same serial worker as decoration. */
    @ReactMethod fun releaseCache(){
        if(closed||!releaseQueued.compareAndSet(false,true))return
        try{worker.execute{
            try{apps=emptyMap();labels.clear();appsAt=null}finally{releaseQueued.set(false)}
        }}catch(_:Exception){releaseQueued.set(false)}
    }
    override fun invalidate(){
        closed=true
        react.removeActivityEventListener(events)
        // Finish the one already-dispatched bounded request so the provider gate is released.
        try{worker.execute{access.close()}}catch(_:Exception){access.close()}
        worker.shutdown()
        super.invalidate()
    }
}
