package com.qtools.originos

import android.os.SystemClock
import java.util.concurrent.Executors
import org.json.JSONObject

/** Separate shell process. No recording APIs or arbitrary paths/commands are exposed. */
class HardwareService @JvmOverloads constructor(private val source:String="Shizuku") : IHardwareService.Stub() {
    private val probe=HardwareProbe(SystemClock::elapsedRealtime,source)
    private val runner=DumpRunner(1600,262144)
    private val worker=Executors.newSingleThreadExecutor()
    private data class Timed<T>(val at:Long,val value:T)
    @Volatile private var thermals=Timed(0L,emptyList<HardwareMath.Thermal>())
    @Volatile private var cpu=Timed<Double?>(0L,null)
    private var lastRequest=-10000L
    private var scheduled=false
    @Volatile private var closed=false

    @Synchronized override fun snapshot(group:String,skipGpuUsage:Boolean):String {
        check(!closed){"Hardware service closed"}
        require(group in setOf("processor","memory","storage","battery"))
        val now=SystemClock.elapsedRealtime()
        val thermal=thermals
        val cpuSample=cpu
        val result=probe.collect(group,if(thermal.at>0&&now-thermal.at in 0L..6000L) thermal.value else emptyList(),skipGpuUsage,thermal.at)
        val values=result.getJSONObject("values")
        val sources=result.getJSONObject("sources")
        val status=result.getJSONObject("status")
        val needThermal=(group=="processor"||group=="battery")&&(values.isNull("cpuTemperature")||values.isNull("gpuTemperature"))
        val needCpu=group=="processor"&&values.isNull("cpuUsage")&&status.optString("cpuUsage")!="Waiting for samples"
        if(needCpu&&cpuSample.at>0&&now-cpuSample.at in 0L..6000L&&cpuSample.value!=null) {
            values.put("cpuUsage",cpuSample.value)
            sources.put("cpuUsage",source+" · dumpsys cpuinfo (OS interval)")
            status.remove("cpuUsage")
            result.getJSONObject("fieldSampledAt").put("cpuUsage",cpuSample.at)
        }
        if((needThermal||needCpu)&&!scheduled&&now-lastRequest>=4000) {
            scheduled=true;lastRequest=now
            try {
                worker.execute {
                    try {
                        if(needThermal) {
                            val values=try { HardwareMath.thermalDump(runner.run(listOf("/system/bin/dumpsys","-t","1","thermalservice"))) } catch(_:Exception) { emptyList() }
                            thermals=Timed(SystemClock.elapsedRealtime(),values)
                        }
                        if(needCpu) {
                            val usage=try {
                                val raw=runner.run(listOf("/system/bin/dumpsys","-t","1","cpuinfo"))
                                val line=raw.lineSequence().map { it.trim() }.lastOrNull { it.contains("% TOTAL:") }
                                HardwareMath.percent(line?.substringBefore("%"))
                            } catch(_:Exception) { null }
                            cpu=Timed(SystemClock.elapsedRealtime(),usage)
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
        for(group in groups){
            check(!closed){"Hardware service closed"}
            // A single unsupported group must not discard the other measurements.
            try{out.put(group,JSONObject(snapshot(group,false)))}catch(_:Exception){}
        }
        return out.toString()
    }
    internal fun closeForDaemon(){closed=true;worker.shutdownNow();runner.close()}
    override fun destroy() {
        closeForDaemon()
        kotlin.system.exitProcess(0)
    }
}
