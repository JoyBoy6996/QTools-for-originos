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
    private var usageCache:String?=null
    private var usageCacheAt=0L
    private var usageCacheDaemon:Boolean?=null
    private fun submit(p:Promise,work:()->Any?){
        if(closed){p.reject("CLOSED","Battery Monitor closed");return}
        if(!engine.post{try{p.resolve(work())}catch(e:Exception){p.reject("BATTERY",e)}})p.reject("CLOSED","Battery worker unavailable")
    }
    @ReactMethod fun visible(value:Boolean,p:Promise)=submit(p){
        engine.setVisible(value)
        val snapshot=engine.snapshot()
        val opts=snapshot.getJSONObject("options")
        // Resume a previously enabled foreground service only on returning to the visible tool.
        if(value&&!snapshot.optBoolean("service")&&opts.optString("mode")=="continuous"){
            if(react.lifecycleState==LifecycleState.RESUMED&&currentActivity!=null){
                try{val i=Intent(react,BatteryMonitorService::class.java);if(Build.VERSION.SDK_INT>=26)react.startForegroundService(i)else react.startService(i)}catch(_:Exception){}
            }
        }
        snapshot.toString()
    }
    @ReactMethod fun consumeOpenBattery(p:Promise){
        main.post{
            val intent=currentActivity?.intent
            val open=intent?.getBooleanExtra(BatteryNotice.EXTRA,false)==true
            intent?.removeExtra(BatteryNotice.EXTRA)
            p.resolve(open)
        }
    }
    @ReactMethod fun snapshot(p:Promise)=submit(p){engine.snapshot().toString()}
    @ReactMethod fun history(plugged:Boolean,id:String?,p:Promise)=submit(p){engine.history(plugged,id).toString()}
    @ReactMethod fun estimates(p:Promise)=submit(p){engine.estimates().toString()}
    @ReactMethod fun health(p:Promise)=submit(p){engine.health().toString()}
    @ReactMethod fun period(key:String,p:Promise)=submit(p){engine.period(key).toString()}
    @ReactMethod fun configure(raw:String,p:Promise){
        if(closed){p.reject("CLOSED","Battery Monitor closed");return}
        try{
            val config=JSONObject(raw)
            if(!engine.post{
                try{
                    val prior=engine.snapshot().getJSONObject("options")
                    val requested=config.optString("mode",prior.getString("mode"))
                    require(requested in setOf("off","efficient","continuous","manual"))
                    val mode=BatteryMath.monitoringMode(requested)
                    val overlay=mode=="continuous"&&config.optBoolean("overlay",prior.optBoolean("overlay",false))
                    val needs=mode=="continuous"
                    if(config.optBoolean("overlay",false))check(needs){"Enable battery monitoring first"}
                    if(needs)check(react.lifecycleState==LifecycleState.RESUMED&&currentActivity!=null){"Open Battery Monitor before starting the service"}
                    if(overlay)check(android.provider.Settings.canDrawOverlays(react)){"Allow display over other apps first"}
                    engine.config(config)
                    val intent=Intent(react,BatteryMonitorService::class.java)
                    if(needs){
                        try{if(!engine.snapshot().optBoolean("service")||config.has("overlay")){if(Build.VERSION.SDK_INT>=26)react.startForegroundService(intent)else react.startService(intent)}}catch(e:Exception){
                            engine.config(JSONObject().put("mode","off").put("overlay",false));throw e
                        }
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
    @ReactMethod fun backup(p:Promise)=submit(p){
        val file=engine.backup()
        share(file,"application/json")
        file.name
    }
    private var restorePromise:Promise?=null
    private val events=object:com.facebook.react.bridge.BaseActivityEventListener(){
        override fun onNewIntent(intent:Intent){
            if(intent.getBooleanExtra(BatteryNotice.EXTRA,false))try{react.getJSModule(com.facebook.react.modules.core.DeviceEventManagerModule.RCTDeviceEventEmitter::class.java).emit("qtools.openBattery",null)}catch(_:Exception){}
        }
        override fun onActivityResult(activity:android.app.Activity,requestCode:Int,resultCode:Int,data:Intent?){
            if(requestCode!=7219)return
            val p=restorePromise?:return;restorePromise=null
            val uri=data?.data
            if(resultCode!=android.app.Activity.RESULT_OK||uri==null){p.resolve(0);return}
            submit(p){engine.restore(uri)}
        }
    }
    override fun initialize(){super.initialize();react.addActivityEventListener(events);}
    @ReactMethod fun restore(p:Promise){
        main.post{
            try{
                check(!closed&&restorePromise==null){"A restore is already in progress"}
                val activity=currentActivity?:error("Open Battery Monitor first")
                restorePromise=p
                activity.startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).setType("application/json").addCategory(Intent.CATEGORY_OPENABLE),7219)
            }catch(e:Exception){restorePromise=null;p.reject("BATTERY_RESTORE",e)}
        }
    }
    private fun share(file:java.io.File,mime:String){
        val uri=FileProvider.getUriForFile(react,react.packageName+".exports",file)
        val intent=Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM,uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        main.post{try{react.startActivity(Intent.createChooser(intent,"Export battery data").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))}catch(_:Exception){}}
    }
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
                val daemon=DaemonProvider.selected(react)
                val now=android.os.SystemClock.elapsedRealtime()
                val cached=usageCache
                if(cached!=null&&usageCacheDaemon==daemon&&now-usageCacheAt in 0L..60000L){p.resolve(cached);return@execute}
                val raw=if(daemon){
                    val client=DaemonClient(react);val capabilities=client.status(2500).optJSONArray("capabilities")?:JSONArray()
                    check((0 until capabilities.length()).any{capabilities.optString(it)=="Battery Monitor"}){"Restart QTools Domain to load Battery Monitor support"}
                    client.call("battery.usage",timeoutOverrideMs=30000)
                }else access.get().usage()
                val data=JSONObject(raw);val rows=data.getJSONArray("rows")
                @Suppress("DEPRECATION")
                val apps=react.packageManager.getInstalledApplications(0).groupBy{it.uid}
                for(i in 0 until rows.length()){
                    val r=rows.getJSONObject(i);val name=r.getString("uid")
                    val m=Regex("u(\\d+)a(\\d+)").matchEntire(name)
                    val uid=name.toIntOrNull()?:m?.let{val u=it.groupValues[1].toIntOrNull();val a=it.groupValues[2].toIntOrNull();if(u==0&&a!=null&&a in 0..89999)10000+a else null}
                    val app=uid?.let{apps[it]?.singleOrNull()}
                    if(app!=null)r.put("label",app.loadLabel(react.packageManager).toString().take(120)).put("packageName",app.packageName)
                    else if(uid==0)r.put("label","System UID 0")
                    else if(uid==1000)r.put("label","Android system")
                    else if(uid==2000)r.put("label","ADB shell")
                    else if(uid!=null&&(apps[uid]?.size?:0)>1)r.put("label","Shared UID "+name)
                }
                val result=data.toString();usageCache=result;usageCacheAt=android.os.SystemClock.elapsedRealtime();usageCacheDaemon=daemon;p.resolve(result)
            }catch(e:Exception){p.reject("BATTERY_USAGE",e)}
            finally{access.idleAfter();usageBusy.set(false)}
        }}catch(e:Exception){usageBusy.set(false);p.reject("BATTERY_USAGE",e)}
    }
    override fun invalidate(){closed=true;react.removeActivityEventListener(events);main.post{restorePromise?.reject("CLOSED","Battery Monitor closed");restorePromise=null};access.close();worker.shutdownNow();engine.post{engine.setVisible(false)};super.invalidate()}
}
