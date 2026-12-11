package com.qtools.originos

import android.os.SystemClock
import java.util.concurrent.Executors
import org.json.JSONObject

/** Separate shell process. No recording APIs or arbitrary paths/commands are exposed. */
class HardwareService @JvmOverloads constructor(private val source:String="Shizuku") : IHardwareService.Stub() {
    private val probe=HardwareProbe(SystemClock::elapsedRealtime,source)
    private val runner=DumpRunner(1600,262144)
    private val worker=Executors.newSingleThreadExecutor()
    @Volatile private var thermals=emptyList<HardwareMath.Thermal>()
    @Volatile private var thermalAt=0L
    @Volatile private var cpuValue:Double?=null
    @Volatile private var cpuAt=0L
    private var lastRequest=-10000L
    private var scheduled=false

    @Synchronized override fun snapshot(group:String,skipGpuUsage:Boolean):String {
        require(group in setOf("processor","memory","storage","battery"))
        val now=SystemClock.elapsedRealtime()
        val result=probe.collect(group,if(now-thermalAt<=6000&&thermalAt>0) thermals else emptyList(),skipGpuUsage)
        val values=result.getJSONObject("values")
        val sources=result.getJSONObject("sources")
        val status=result.getJSONObject("status")
        val needThermal=(group=="processor"||group=="battery")&&(values.isNull("cpuTemperature")||values.isNull("gpuTemperature"))
        val needCpu=group=="processor"&&values.isNull("cpuUsage")&&status.optString("cpuUsage")!="Waiting for samples"
        if(needCpu&&cpuAt>0&&now-cpuAt<=6000&&cpuValue!=null) {
            values.put("cpuUsage",cpuValue)
            sources.put("cpuUsage",source+" · dumpsys cpuinfo (OS interval)")
            status.remove("cpuUsage")
        }
        if((needThermal||needCpu)&&!scheduled&&now-lastRequest>=4000) {
            scheduled=true;lastRequest=now
            try {
                worker.execute {
                    try {
                        if(needThermal) {
                            thermals=try { HardwareMath.thermalDump(runner.run(listOf("/system/bin/dumpsys","-t","1","thermalservice"))) } catch(_:Exception) { emptyList() }
                            thermalAt=SystemClock.elapsedRealtime()
                        }
                        if(needCpu) {
                            cpuValue=try {
                                val raw=runner.run(listOf("/system/bin/dumpsys","-t","1","cpuinfo"))
                                val line=raw.lineSequence().map { it.trim() }.lastOrNull { it.contains("% TOTAL:") }
                                HardwareMath.percent(line?.substringBefore("%"))
                            } catch(_:Exception) { null }
                            cpuAt=SystemClock.elapsedRealtime()
                        }
                    } finally { synchronized(this) { scheduled=false } }
                }
            } catch(_:Exception) { scheduled=false }
        }
        return result.toString()
    }
    @Synchronized override fun snapshotBatch(groups:Array<String>):String {
        require(groups.size in 1..4&&groups.distinct().size==groups.size&&groups.all{it in setOf("processor","memory","storage","battery")})
        val out=JSONObject()
        for(group in groups)out.put(group,JSONObject(snapshot(group,false)).put("sampledAt",SystemClock.elapsedRealtime()))
        return out.toString()
    }
    internal fun closeForDaemon(){worker.shutdownNow();runner.close()}
    override fun destroy() {
        closeForDaemon()
        kotlin.system.exitProcess(0)
    }
}
