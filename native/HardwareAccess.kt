package com.qtools.originos

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import org.json.JSONObject
import org.json.JSONArray
import rikka.shizuku.Shizuku

/** Used only by the hardware metrics worker. Binding is independent of FPS monitoring. */
internal class HardwareAccess(private val context: Context,private val api:DeviceMetrics) {
    private val direct=HardwareProbe(SystemClock::elapsedRealtime,"Direct")
    private val main=Handler(Looper.getMainLooper())
    private val args=Shizuku.UserServiceArgs(ComponentName(context.packageName,HardwareService::class.java.name))
        .tag("qtools_hardware").processNameSuffix("hardware").daemon(false).version(3)
    @Volatile private var remote:IHardwareService?=null
    @Volatile private var state="Not connected"
    @Volatile private var closed=false
    private var connection:ServiceConnection?=null
    private var nextBind=0L
    private val idle=Runnable { release() }
    private val publicCache=mutableMapOf<String,Pair<Long,JSONObject>>()
    private fun authorized():Boolean = try { Shizuku.pingBinder()&&Shizuku.checkSelfPermission()==PackageManager.PERMISSION_GRANTED } catch(_:Exception){false}

    private fun release(){
        main.removeCallbacks(idle)
        val old=connection
        connection=null;remote=null;state="Not connected"
        if(old!=null)try { Shizuku.unbindUserService(args,old,true) } catch(_:Exception) {}
    }
    private fun touch() {
        main.post {
            if(closed)return@post
            if(!authorized()){release();state="Shizuku unavailable or not authorized";return@post}
            main.removeCallbacks(idle);main.postDelayed(idle,10000)
            if(remote?.asBinder()?.isBinderAlive==true)return@post
            if(remote!=null){release();main.postDelayed(idle,10000)}
            if(connection!=null||SystemClock.elapsedRealtime()<nextBind)return@post
            val c=object:ServiceConnection{
                override fun onServiceConnected(name:ComponentName,binder:IBinder){
                    if(connection!==this||closed)return
                    remote=IHardwareService.Stub.asInterface(binder);state="Connected"
                }
                override fun onServiceDisconnected(name:ComponentName){
                    if(connection!==this)return
                    remote=null;connection=null;state="Disconnected";nextBind=SystemClock.elapsedRealtime()+5000
                }
            }
            connection=c;state="Connecting"
            try {
                Shizuku.bindUserService(args,c)
                main.postDelayed({if(connection===c&&remote==null){release();state="Connection timed out";nextBind=SystemClock.elapsedRealtime()+5000}},5000)
            } catch(_:Exception) {
                release();state="Connection failed";nextBind=SystemClock.elapsedRealtime()+5000
            }
        }
    }
    fun close(){closed=true;main.post { release() }}

    private fun merge(target:JSONObject,from:JSONObject) {
        val values=target.getJSONObject("values"); val sources=target.getJSONObject("sources");val statuses=target.getJSONObject("status")
        val v=from.getJSONObject("values");val s=from.getJSONObject("sources");val status=from.getJSONObject("status")
        val before=PerformanceSampleTimes.presentKeys(values)
        val times=target.optJSONObject("fieldSampledAt")?:JSONObject().also{target.put("fieldSampledAt",it)}
        for(key in v.keys()) {
            if(key=="cores"||key=="thermalSensors")continue
            if(values.isNull(key)&&!v.isNull(key)){
                values.put(key,v.get(key));sources.put(key,s.optString(key,"Shell"));statuses.remove(key)
            }else if(values.isNull(key)&&!status.isNull(key)){
                val local=statuses.optString(key)
                val other=status.optString(key)
                statuses.put(key,if(other=="Waiting for samples")other else if(local=="Permission denied"||other=="Permission denied")"Permission denied" else other)
            }
        }
        // Prefer a complete paired capacity reading over mixing two battery supplies.
        if(!v.isNull("batteryHealthPercent")&&!s.isNull("batteryHealthPercent")&&sources.optString("batteryHealthPercent")==s.optString("batteryHealthPercent")) {
            for(key in listOf("batteryFullMah","batteryDesignMah","batterySupply"))if(!v.isNull(key)){values.put(key,v.get(key));sources.put(key,s.optString(key,"Shell"));statuses.remove(key)}
        }
        val a=values.optJSONArray("cores");val b=v.optJSONArray("cores")
        if(b!=null){
            val cores=sortedMapOf<Int,JSONObject>()
            if(a!=null)for(i in 0 until a.length()){val c=a.getJSONObject(i);cores[c.getInt("id")]=c}
            for(i in 0 until b.length()){
                val c=b.getJSONObject(i);val id=c.getInt("id");val existing=cores[id]
                if(existing==null){cores[id]=c;continue}
                for(k in listOf("online","minMHz","maxMHz","scalingMaxMHz","usage","policy"))if(existing.isNull(k)&&!c.isNull(k))existing.put(k,c.get(k))
                if(existing.isNull("mhz")&&!c.isNull("mhz")&&existing.opt("online")!=false){
                    existing.put("mhz",c.get("mhz")).put("source",c.opt("source")?:JSONObject.NULL).put("status","Live")
                }else if(existing.isNull("mhz")&&existing.opt("online")!=false&&c.optString("status")=="Permission denied")existing.put("status","Permission denied")
                if(existing.opt("online")==false)existing.put("mhz",JSONObject.NULL).put("usage",JSONObject.NULL).put("status","Offline")
            }
            values.put("cores",JSONArray(cores.values.toList()))
            values.put("cpuCores",cores.size)
            val max=cores.values.mapNotNull { it.optDouble("mhz",Double.NaN).takeIf { f->f.isFinite() } }.maxOrNull()
            values.put("cpuFrequency",max?:JSONObject.NULL)
            if(max!=null){sources.put("cpuFrequency","Direct / shell · core samples");statuses.remove("cpuFrequency");sources.put("cpuCores","Direct / shell · CPU topology")}
        }
        val thermal=v.optJSONArray("thermalSensors")
        if(thermal!=null){
            val combined=linkedMapOf<String,JSONObject>()
            for(arr in listOfNotNull(values.optJSONArray("thermalSensors"),thermal))for(i in 0 until arr.length()){
                val item=arr.getJSONObject(i);val key=item.optString("kind")+":"+item.optString("name")
                if(!combined.containsKey(key)||item.optLong("sampledAt",-1)>combined.getValue(key).optLong("sampledAt",-1))combined[key]=item
            }
            values.put("thermalSensors",JSONArray(combined.values.toList()))
        }
        PerformanceSampleTimes.mergeNew(times,before,values,from,from.optLong("sampledAt",SystemClock.elapsedRealtime()))
    }
    private var batchRetryAt=0L
    private var batchProvider:Boolean?=null
    private var batchLegacy=false
    private var legacyCursor=0
    private val directRetryAt=mutableMapOf<String,Long>()
    private val reportRetryAt=mutableMapOf<String,Long>()
    // Only the metrics worker calls this method.
    fun recordingSnapshots(groups:List<String>,reportSampling:Boolean=false):List<JSONObject?> {
        val shellGroups=groups.filter{it in setOf("processor","memory","storage","battery")}
        val daemon=DaemonProvider.selected(context)
        if(batchProvider!=daemon){batchProvider=daemon;batchRetryAt=0L;batchLegacy=false;legacyCursor=0;directRetryAt.clear();reportRetryAt.clear()}
        val now=SystemClock.elapsedRealtime()
        var batch:JSONObject?=null
        if(shellGroups.isNotEmpty()&&now>=batchRetryAt){
            try{
                if(daemon){
                    main.post{release()}
                    val client=DaemonClient(context)
                    if(batchLegacy){
                        // Explicitly unsupported batch protocol: one legacy request per
                        // cycle, never fan out after a timeout or disconnected daemon.
                        val order=listOf("processor","battery","memory","storage")
                        val group=(0 until order.size).map{order[(legacyCursor+it)%order.size]}
                            .first{it in shellGroups}
                        legacyCursor=(order.indexOf(group)+1)%order.size
                        batch=JSONObject().put(group,JSONObject(client.call("hardware",JSONObject().put("group",group).put("skipGpu",false),4000)))
                    }else batch=JSONObject(client.call("hardware.batch",JSONObject().put("groups",JSONArray(shellGroups)),4000))
                }else if(authorized()){
                    touch()
                    remote?.takeIf{it.asBinder().isBinderAlive}?.let{batch=JSONObject(it.snapshotBatch(shellGroups.toTypedArray()))}
                }
            }catch(e:Exception){
                if(daemon&&!batchLegacy&&e.message=="Unsupported protocol or operation")batchLegacy=true
                else batchRetryAt=SystemClock.elapsedRealtime()+30000
            }
        }
        return groups.map{group->try{snapshot(group,batch?.optJSONObject(group),true,reportSampling)}catch(_:Exception){null}}
    }
    private fun missingRecordingFields(group:String,values:JSONObject):Boolean {
        val fields=when(group){
            "processor"->listOf("cpuUsage","gpuUsage","gpuFrequency","gpuMaxFrequency","cpuTemperature","gpuTemperature")
            "battery"->listOf("batteryCycles","batteryFullMah","batteryDesignMah","batteryHealthPercent","batteryC","batteryMa","batteryVoltage","batteryPowerW")
            "memory"->listOf("ramAvailable","swapUsed","ramType","memoryFrequency")
            "storage"->listOf("diskReadMiBs","diskWriteMiBs","storageModel","storageTechnology")
            else->emptyList()
        }
        val cores=values.optJSONArray("cores")
        return fields.any{values.isNull(it)}||(group=="processor"&&(cores==null||cores.length()==0||(0 until cores.length()).any{i->
            val c=cores.getJSONObject(i);c.opt("online")!=false&&(c.isNull("mhz")||c.isNull("usage")||c.isNull("scalingMaxMHz"))
        }))
    }
    fun snapshot(group:String,recordingShell:JSONObject?=null,recording:Boolean=false,reportSampling:Boolean=false):JSONObject {
        require(group in setOf("processor","memory","storage","battery","display","network"))
        val now=SystemClock.elapsedRealtime()
        val interval=when(group){"processor"->2000L;"storage"->5000L;else->1000L}
        val cached=publicCache[group]
        val publicMetrics=if(cached==null||now-cached.first>=interval){
            api.snapshot(false,group=="battery",group=="network",group,networkMaxGapMs=PerformanceCadence.NETWORK_MAX_GAP_MS).also { publicCache[group]=SystemClock.elapsedRealtime() to it }
        }else cached.second
        val result=recordingShell?:direct.collect(group)
        val values=result.getJSONObject("values");val sources=result.getJSONObject("sources");val statuses=result.getJSONObject("status")
        val times=result.optJSONObject("fieldSampledAt")?:JSONObject().also{result.put("fieldSampledAt",it)}
        PerformanceSampleTimes.fillMissing(times,values,result.optLong("sampledAt",SystemClock.elapsedRealtime()))
        val publicAt=publicCache[group]?.first?:now
        val fields=when(group) {
            "processor" -> listOf("soc","device","os")
            "memory" -> listOf("ramUsed","ramTotal","ramAvailable","ramInstalledGB","ramLow","ramThreshold")
            "storage" -> listOf("storageTotal","storageUsed","storageAvailable","storageInstalledGB")
            "battery" -> listOf("batteryC","batteryMa","batteryPercent","batteryVoltage","batteryHealth","charging","thermalStatus","batteryCycles","batteryChargeMah","batteryTechnology","batteryStatus","batteryPowerW","batteryCurrentAverageMa","thermalHeadroom")
            "display" -> listOf("dashboardDisplayHz","resolution","uptimeSeconds","device","soc","os")
            else -> listOf("connection","rxKBps","txKBps","rxBytes","txBytes")
        }
        for(key in fields){
            val item=publicMetrics.opt(key)
            if(item!=null&&item!=JSONObject.NULL){
                values.put(key,item);sources.put(key,if(group=="network"&&key!="connection")"Android TrafficStats · device-wide" else "Android API");statuses.remove(key)
                if(item is Number)times.put(key,publicAt)
            }
            else if(values.isNull(key)){values.put(key,JSONObject.NULL);if(!statuses.has(key))statuses.put(key,"Not exposed or unreadable")}
        }
        // Keep direct-only vendor readings rather than fabricating missing metrics.
        if(recording){
            // The recorder can back off optional, unavailable metadata independently of
            // overlay requests; processor/GPU probing is unchanged.
            val reportBackoff=reportSampling&&group in setOf("battery","memory","storage")
            val retries=if(reportBackoff)reportRetryAt else directRetryAt
            if(recordingShell!=null&&missingRecordingFields(group,values)&&now>=(retries[group]?:0L)){
                val before=PerformanceSampleTimes.presentKeys(values)
                val local=direct.collect(group)
                merge(result,local)
                val useful=PerformanceSampleTimes.mergeNew(times,before,values,local,local.optLong("sampledAt",SystemClock.elapsedRealtime()))
                // Unsupported optional sensors do not force another full duplicate probe
                // every second. Retry periodically, or continue if it supplies useful data.
                val importantMissing=when(group){
                    "battery"->listOf("batteryMa","batteryVoltage","batteryPowerW","batteryC").any{values.isNull(it)}
                    "memory"->listOf("ramAvailable","swapUsed").any{values.isNull(it)}
                    "storage"->listOf("diskReadMiBs","diskWriteMiBs").any{values.isNull(it)}
                    else->true
                }
                retries[group]=if(useful)0L else SystemClock.elapsedRealtime()+if(reportBackoff&&!importantMissing)30000L else 5000L
            }
            val message=if(group in setOf("display","network"))"Direct readings sufficient"
                else if(recordingShell==null)"Direct readings; privileged sample unavailable"
                else if(DaemonProvider.selected(context))"QTools Daemon connected" else "Connected"
            return result.put("shell",message).put("sampledAt",SystemClock.elapsedRealtime())
        }
        val cores=values.optJSONArray("cores")
        val missingCore=cores!=null&&(0 until cores.length()).any { i-> val c=cores.getJSONObject(i);c.opt("online")!=false&&(c.isNull("mhz")||c.isNull("usage")||c.isNull("maxMHz")||c.isNull("scalingMaxMHz")) }
        val missingThermal=values.optJSONArray("thermalSensors")?.length()==0
        val needsShell=(values.keys().asSequence().any { values.isNull(it) }||missingCore||missingThermal)
        if(group in setOf("processor","memory","storage","battery")&&needsShell&&DaemonProvider.selected(context)){
            main.post{release()}
            val message=try{
                merge(result,JSONObject(DaemonClient(context).call("hardware",JSONObject().put("group",group).put("skipGpu",!values.isNull("gpuUsage")))))
                "QTools Daemon connected"
            }catch(_:Exception){"QTools Daemon unavailable"}
            return result.put("shell",message).put("sampledAt",SystemClock.elapsedRealtime())
        }
        if(group in setOf("processor","memory","storage","battery")&&needsShell&&authorized()) {
            touch()
            val service=remote
            if(service!=null&&service.asBinder().isBinderAlive)try {
                val shell=JSONObject(service.snapshot(group,!values.isNull("gpuUsage")))
                merge(result,shell)
            }catch(_:Exception){main.post { if(remote===service){release();nextBind=SystemClock.elapsedRealtime()+3000;state="Read failed"} }}
        }else if(group in setOf("processor","memory","storage","battery")&&!authorized()){
            main.post {release();state="Shizuku unavailable or not authorized"}
        }
        // Capacity health is derived only in the probe from a matched pair on one battery supply.
        // Never combine capacity measurements from different sources to calculate health.
        return result.put("shell",if(!needsShell) "Direct readings sufficient" else if(authorized()) state else "Shizuku unavailable or not authorized").put("sampledAt",SystemClock.elapsedRealtime())
    }
}
