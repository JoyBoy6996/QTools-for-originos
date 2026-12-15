package com.qtools.originos

import android.content.pm.ApplicationInfo
import android.os.Process
import android.os.SystemClock
import com.facebook.react.bridge.Promise
import com.facebook.react.bridge.ReactApplicationContext
import com.facebook.react.bridge.ReactContextBaseJavaModule
import com.facebook.react.bridge.ReactMethod
import com.facebook.react.common.LifecycleState
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/** UI-only, isolated read lane. No mutation gate, monitor checkpoint or telemetry work. */
class CpuAppsModule(private val react:ReactApplicationContext):ReactContextBaseJavaModule(react){
    override fun getName()="QToolsCpuApps"
    private val worker=Executors.newSingleThreadExecutor()
    private val busy=AtomicBoolean(false)
    private val generation=AtomicInteger()
    private val releaseQueued=AtomicBoolean(false)
    private val access=ToolsAccess(react,CpuAppsService::class.java,"cpu_apps_v1"){ICpuAppsService.Stub.asInterface(it)}
    @Volatile private var closed=false
    private var apps:List<ApplicationInfo> = emptyList()
    private var appsAt=-60000L
    private val labels=HashMap<String,String>()
    private fun clear(){apps=emptyList();appsAt=-60000L;labels.clear()}
    private fun foreground(){check(!closed&&react.lifecycleState==LifecycleState.RESUMED&&currentActivity!=null){"Open Processor & graphics in the foreground"}}
    @ReactMethod fun readApps(promise:Promise){
        if(closed||!busy.compareAndSet(false,true)){promise.reject("BUSY","CPU app reading is busy");return}
        val token=generation.get()
        try{worker.execute{
            try{
                foreground()
                check(generation.get()==token){"CPU app reading expired; retry"}
                check(Process.myUid()/100000==0){"Android owner profile required"}
                val daemon=DaemonProvider.selected(react)
                val raw=if(daemon)DaemonClient(react).call("cpu.apps",timeoutOverrideMs=10000)
                    else access.get().readApps()
                foreground()
                check(generation.get()==token&&daemon==DaemonProvider.selected(react)){"CPU app reading expired; retry"}
                val obj=JSONObject(raw)
                val rows=obj.getJSONArray("rows")
                val cpu=ArrayList<CpuAppsPolicy.ProcessCpu>()
                val ps=ArrayList<RamProcessParser.Row>()
                for(i in 0 until rows.length()){
                    val row=rows.getJSONObject(i)
                    val pid=row.getInt("pid");val name=row.getString("name")
                    cpu.add(CpuAppsPolicy.ProcessCpu(pid,name,row.getDouble("corePercent")))
                    ps.add(RamProcessParser.Row(pid,row.getInt("uid"),name,null))
                }
                val now=SystemClock.elapsedRealtime()
                if(now-appsAt>=60000){
                    @Suppress("DEPRECATION")
                    val installed=react.packageManager.getInstalledApplications(0)
                    apps=installed;appsAt=now;labels.clear()
                }
                val byPackage=apps.associateBy{it.packageName}
                val measured=CpuAppsPolicy.aggregate(CpuAppsPolicy.Sample(obj.getLong("intervalMs"),obj.getLong("ageMs"),cpu),ps,
                    apps.map{CpuAppsPolicy.App(it.packageName,it.uid)},obj.getInt("cores"))
                val out=JSONArray()
                for(row in measured){
                    val info=byPackage.getValue(row.pkg)
                    val label=labels.getOrPut(row.pkg){try{info.loadLabel(react.packageManager).toString().ifBlank{row.pkg}}catch(_:Exception){row.pkg}}
                    out.put(JSONObject().put("packageName",row.pkg).put("label",label).put("percent",row.percent))
                }
                check(generation.get()==token){"CPU app reading expired; retry"}
                promise.resolve(JSONObject().put("rows",out).put("intervalMs",obj.getLong("intervalMs"))
                    .put("ageMs",obj.getLong("ageMs")).put("cores",obj.getInt("cores")).put("source",obj.getString("source")).put("provider",if(daemon)"Domain" else "Shizuku").toString())
            }catch(e:Exception){promise.reject("CPU_APPS",e)}
            finally{
                if(generation.get()!=token||closed){clear();access.disconnect()}else access.idleAfter()
                busy.set(false)
            }
        }}catch(e:Exception){busy.set(false);promise.reject("CPU_APPS",e)}
    }
    @ReactMethod fun release(){
        generation.incrementAndGet()
        // Serial cleanup also covers release racing with the read's finally block.
        if(closed||!releaseQueued.compareAndSet(false,true))return
        try{worker.execute{try{clear();access.disconnect()}finally{releaseQueued.set(false)}}}
        catch(_:Exception){releaseQueued.set(false)}
    }
    override fun invalidate(){closed=true;generation.incrementAndGet();access.close();worker.shutdown();super.invalidate()}
}
