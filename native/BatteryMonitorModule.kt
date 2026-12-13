package com.qtools.originos

import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Bundle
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
    private val engineWorker=java.util.concurrent.ThreadPoolExecutor(1,1,15,java.util.concurrent.TimeUnit.SECONDS,
        java.util.concurrent.ArrayBlockingQueue<Runnable>(8)).apply{allowCoreThreadTimeOut(true)}
    private fun remote(method:String,args:Bundle?=null)=QpeProcess.value(react,"battery."+method,args)
    private fun visibleNow()=react.lifecycleState==LifecycleState.RESUMED&&currentActivity!=null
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
        try{engineWorker.execute{try{p.resolve(work())}catch(e:Exception){p.reject("BATTERY",e)}}}
        catch(e:Exception){p.reject("CLOSED",e)}
    }
    @ReactMethod fun visible(value:Boolean,p:Promise)=submit(p){
        remote("visible",Bundle().apply{putBoolean("visible",value);putBoolean("allowStart",visibleNow())})
    }
    @ReactMethod fun consumeOpenBattery(p:Promise){
        main.post{
            val intent=currentActivity?.intent
            val open=intent?.getBooleanExtra(BatteryNotice.EXTRA,false)==true
            intent?.removeExtra(BatteryNotice.EXTRA)
            p.resolve(open)
        }
    }
    @ReactMethod fun snapshot(p:Promise)=submit(p){remote("snapshot")}
    @ReactMethod fun history(plugged:Boolean,id:String?,p:Promise)=submit(p){remote("history",Bundle().apply{putBoolean("plugged",plugged);putString("id",id)})}
    @ReactMethod fun refreshSessionUsage(id:String,p:Promise)=submit(p){
        check(react.lifecycleState==LifecycleState.RESUMED&&currentActivity!=null){"Open Battery Monitor first"}
        remote("refreshSessionUsage",Bundle().apply{putString("id",id)}).toBooleanStrict()
    }
    @ReactMethod fun estimates(p:Promise)=submit(p){remote("estimates")}
    @ReactMethod fun health(p:Promise)=submit(p){remote("health")}
    @ReactMethod fun period(key:String,p:Promise)=submit(p){remote("period",Bundle().apply{putString("key",key)})}
    @ReactMethod fun configure(raw:String,p:Promise)=submit(p){
        remote("configure",Bundle().apply{putString("raw",raw);putBoolean("allowStart",visibleNow())})
    }
    @ReactMethod fun requestOverlay(p:Promise){
        try{
            if(android.provider.Settings.canDrawOverlays(react)){p.resolve(true);return}
            val activity=currentActivity?:error("Open Battery Monitor first")
            main.post{try{activity.startActivity(Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,android.net.Uri.parse("package:"+react.packageName)));p.resolve(false)}catch(e:Exception){p.reject("BATTERY_OVERLAY",e)}}
        }catch(e:Exception){p.reject("BATTERY_OVERLAY",e)}
    }
    @ReactMethod fun clear(p:Promise)=submit(p){remote("clear").toBooleanStrict()}
    @ReactMethod fun backup(p:Promise)=submit(p){
        val file=java.io.File(remote("backup"))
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
            submit(p){remote("restore",Bundle().apply{putString("uri",uri.toString())}).toInt()}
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
        val file=java.io.File(remote("export",Bundle().apply{putString("id",id);putString("format",format)}))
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
    override fun invalidate(){closed=true;react.removeActivityEventListener(events);main.post{restorePromise?.reject("CLOSED","Battery Monitor closed");restorePromise=null};access.close();worker.shutdownNow();engineWorker.shutdownNow();super.invalidate()}
}
