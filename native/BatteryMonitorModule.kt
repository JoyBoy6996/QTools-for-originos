package com.qtools.originos

import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.content.FileProvider
import com.facebook.react.bridge.Promise
import com.facebook.react.bridge.ReactApplicationContext
import com.facebook.react.bridge.ReactContextBaseJavaModule
import com.facebook.react.bridge.ReactMethod
import com.facebook.react.common.LifecycleState
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class BatteryMonitorModule(private val react:ReactApplicationContext):ReactContextBaseJavaModule(react){
    override fun getName()="QToolsBatteryMonitor"
    private val engine by lazy{BatteryEngine.get(react)}
    private val worker=Executors.newSingleThreadExecutor()
    private val usageBusy=AtomicBoolean(false)
    private val main=Handler(Looper.getMainLooper())
    private val access=ToolsAccess(react,BatteryUsageService::class.java,"battery_usage_v1"){IBatteryUsageService.Stub.asInterface(it)}
    @Volatile private var closed=false
    private fun submit(p:Promise,work:()->Any?){
        if(closed){p.reject("CLOSED","Battery Monitor closed");return}
        if(!engine.post{try{p.resolve(work())}catch(e:Exception){p.reject("BATTERY",e)}})p.reject("CLOSED","Battery worker unavailable")
    }
    @ReactMethod fun visible(value:Boolean,p:Promise)=submit(p){engine.setVisible(value);engine.snapshot().toString()}
    @ReactMethod fun snapshot(p:Promise)=submit(p){engine.snapshot().toString()}
    @ReactMethod fun history(plugged:Boolean,id:String?,p:Promise)=submit(p){engine.history(plugged,id).toString()}
    @ReactMethod fun estimates(p:Promise)=submit(p){engine.estimates().toString()}
    @ReactMethod fun configure(raw:String,p:Promise){
        if(closed){p.reject("CLOSED","Battery Monitor closed");return}
        try{
            val config=JSONObject(raw)
            if(!engine.post{
                try{
                    val prior=engine.snapshot().getJSONObject("options")
                    val mode=config.optString("mode",prior.getString("mode"))
                    val overlay=config.optBoolean("overlay",prior.optBoolean("overlay",false))
                    val needs=mode=="continuous"||overlay
                    if(needs)check(react.lifecycleState==LifecycleState.RESUMED&&currentActivity!=null){"Open Battery Monitor before starting the service"}
                    if(overlay)check(android.provider.Settings.canDrawOverlays(react)){"Allow display over other apps first"}
                    engine.config(config)
                    val intent=Intent(react,BatteryMonitorService::class.java)
                    if(needs){
                        if(Build.VERSION.SDK_INT>=26)react.startForegroundService(intent)else react.startService(intent)
                    }else react.stopService(intent)
                    p.resolve(engine.snapshot().toString())
                }catch(e:Exception){p.reject("BATTERY_CONFIG",e)}
            })p.reject("CLOSED","Battery worker unavailable")
        }catch(e:Exception){p.reject("BATTERY_CONFIG",e)}
    }
    @ReactMethod fun requestOverlay(p:Promise){
        try{
            if(android.provider.Settings.canDrawOverlays(react)){p.resolve(true);return}
            val activity=currentActivity?:error("Open Battery Monitor first")
            main.post{try{activity.startActivity(Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,android.net.Uri.parse("package:"+react.packageName)));p.resolve(false)}catch(e:Exception){p.reject("BATTERY_OVERLAY",e)}}
        }catch(e:Exception){p.reject("BATTERY_OVERLAY",e)}
    }
    @ReactMethod fun clear(p:Promise)=submit(p){engine.clear();true}
    @ReactMethod fun export(id:String,format:String,p:Promise)=submit(p){
        val file=engine.export(id,format)
        val uri=FileProvider.getUriForFile(react,react.packageName+".exports",file)
        val intent=Intent(Intent.ACTION_SEND).setType(when(format){"json"->"application/json";"csv"->"text/csv";else->"application/pdf"})
            .putExtra(Intent.EXTRA_STREAM,uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        main.post{try{react.startActivity(Intent.createChooser(intent,"Export battery session").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))}catch(_:Exception){}}
        file.name
    }
    @ReactMethod fun appUsage(p:Promise){
        if(closed||!usageBusy.compareAndSet(false,true)){p.reject("BUSY","Battery accounting already running");return}
        try{worker.execute{
            try{
                check(react.lifecycleState==LifecycleState.RESUMED&&currentActivity!=null){"Open Battery Monitor first"}
                check(android.os.Process.myUid()/100000==0){"Owner profile required"}
                val raw=if(DaemonProvider.selected(react)){
                    val client=DaemonClient(react);val capabilities=client.status(2500).optJSONArray("capabilities")?:JSONArray()
                    check((0 until capabilities.length()).any{capabilities.optString(it)=="Battery Monitor"}){"Restart QTools Domain to load Battery Monitor support"}
                    client.call("battery.usage",timeoutOverrideMs=8000)
                }else access.get().usage()
                val data=JSONObject(raw);val rows=data.getJSONArray("rows")
                @Suppress("DEPRECATION")
                val apps=react.packageManager.getInstalledApplications(0).groupBy{it.uid}
                for(i in 0 until rows.length()){
                    val r=rows.getJSONObject(i);val name=r.getString("uid")
                    val m=Regex("u(\\d+)a(\\d+)").matchEntire(name)
                    val uid=name.toIntOrNull()?:m?.let{val u=it.groupValues[1].toIntOrNull();val a=it.groupValues[2].toIntOrNull();if(u==0&&a!=null&&a in 0..89999)10000+a else null}
                    val app=uid?.let{apps[it]?.singleOrNull()}
                    if(app!=null)r.put("label",app.loadLabel(react.packageManager).toString()).put("packageName",app.packageName)
                }
                p.resolve(data.toString())
            }catch(e:Exception){p.reject("BATTERY_USAGE",e)}
            finally{access.idleAfter();usageBusy.set(false)}
        }}catch(e:Exception){usageBusy.set(false);p.reject("BATTERY_USAGE",e)}
    }
    override fun invalidate(){closed=true;access.close();worker.shutdownNow();engine.post{engine.setVisible(false)};super.invalidate()}
}
