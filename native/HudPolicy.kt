package com.qtools.originos

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/** Stable IDs and geometry. No recording or privilege operations. */
internal object HudPolicy {
    val groups = linkedMapOf(
        "Performance" to listOf("fps","average","low","low5","frameTime","fpsGraph","frameGraph","refresh"),
        "CPU" to listOf("cpuUsage","cpuTemperature","cpuFrequency","little","middle","big","prime","coreUsage"),
        "GPU" to listOf("gpuUsage","gpuFrequency","gpuTemperature"),
        "Memory" to listOf("ramUsed","ramAvailable","ramPercent","swapUsed","zramMemory","memoryFrequency"),
        "Battery" to listOf("batteryPercent","batteryC","batteryPowerW","batteryMa","batteryVoltage","thermalStatus"),
        "Network" to listOf("rxKBps","txKBps","connection"))
    val ids=groups.values.flatten().toSet()
    val labels=mapOf("fps" to "FPS","average" to "AVG","low" to "1%L","low5" to "5%L","frameTime" to "FT","refresh" to "Hz",
        "cpuUsage" to "CPU","cpuTemperature" to "CPU T","cpuFrequency" to "CPU MHz","little" to "LITTLE","middle" to "MID","big" to "BIG","prime" to "PRIME","coreUsage" to "CORES",
        "gpuUsage" to "GPU","gpuFrequency" to "GPU MHz","gpuTemperature" to "GPU T","ramUsed" to "RAM","ramAvailable" to "FREE","ramPercent" to "RAM %",
        "swapUsed" to "SWAP","zramMemory" to "ZRAM","memoryFrequency" to "DDR","batteryPercent" to "BAT","batteryC" to "TEMP","batteryPowerW" to "PWR",
        "batteryMa" to "mA","batteryVoltage" to "V","thermalStatus" to "THERM","rxKBps" to "NET↓","txKBps" to "NET↑","connection" to "NET")
    val graphs=setOf("fpsGraph","frameGraph")
    val mainDefault=listOf("fps","cpuUsage","cpuTemperature","gpuUsage","gpuTemperature","batteryC","batteryPowerW")
    val secondaryDefault=listOf("ramUsed","gpuUsage","batteryC","batteryPowerW")
    fun normalize(raw:JSONArray?,fallback:List<String>):List<String> =
        if(raw==null)fallback else (0 until minOf(raw.length(),64)).map{raw.optString(it)}.filter{it in ids}.distinct()
    fun requiredGroups(ids:Set<String>):Set<String> = buildSet {
        if(ids.any{it in groups.getValue("CPU")||it in groups.getValue("GPU")})add("processor")
        if(ids.any{it in groups.getValue("Memory")})add("memory")
        if(ids.any{it in groups.getValue("Battery")})add("battery")
        if(ids.any{it in groups.getValue("Network")})add("network")
        if("refresh" in ids)add("display")
    }
    fun rows(metrics:List<String>,layout:String):List<List<String>> =
        metrics.filterNot{it in graphs}.let { if(layout=="stacked")it.chunked(4) else listOf(it).filter{r->r.isNotEmpty()} }
    // Character slots are measured in fixed monospace cells, not from current values.
    fun cells(id:String):Int=when(id){"fps","average","low","low5"->4;"cpuUsage","gpuUsage","ramPercent","batteryPercent"->5;"cpuTemperature","gpuTemperature","batteryC"->7;"coreUsage"->36;"connection"->16;"rxKBps","txKBps"->12;else->9}
    private fun freshCore(raw:Map<String,JSONObject>,core:JSONObject,suffix:String,now:Long):Boolean {
        val at=raw["processor"]?.optJSONObject("fieldSampledAt")?.optLong("core"+core.optInt("id")+suffix,-1L)?:-1L
        return core.opt("online")!=false&&at>=0&&now-at in 0L..4000L
    }
    fun value(id:String,live:JSONObject,raw:Map<String,JSONObject>,now:Long):String {
        fun field(group:String,key:String):Double? {
            val g=raw[group]?:return null
            val freshness=if(group=="processor")4000L else 7000L
            val at=g.optJSONObject("fieldSampledAt")?.optLong(key,-1)?:-1
            return g.optJSONObject("values")?.optDouble(key,Double.NaN)?.takeIf{it.isFinite()&&at>=0&&now-at in 0L..freshness}
        }
        fun liveNumber(key:String)=live.optDouble(key,Double.NaN).takeIf(Double::isFinite)
        fun f(v:Double?,unit:String="",digits:Int=0)=v?.takeIf(Double::isFinite)?.let{String.format(Locale.US,"%.${digits}f%s",it,unit)}?:"—"
        fun num(group:String,key:String=id,unit:String="",digits:Int=0)=f(field(group,key),unit,digits)
        fun cores():List<JSONObject> {
            val g=raw["processor"]?:return emptyList()
            if(now-g.optLong("sampledAt",-1) !in 0L..4000L)return emptyList()
            val a=g.optJSONObject("values")?.optJSONArray("cores")?:return emptyList()
            return (0 until a.length()).mapNotNull{a.optJSONObject(it)}
        }
        return when(id){
            "fps","average","low","low5"->f(liveNumber(id))
            "frameTime"->f(live.optJSONArray("frameTimes")?.let{a->if(a.length()>0)a.optDouble(a.length()-1,Double.NaN) else null},"ms",1)
            "refresh"->num("display","dashboardDisplayHz","Hz")
            "cpuUsage","gpuUsage"->num("processor",unit="%")
            "cpuTemperature","gpuTemperature"->num("processor",unit="°C")
            "cpuFrequency","gpuFrequency"->num("processor",unit="MHz")
            "little","middle","big","prime"->{
                val groups=cores().filter{!it.isNull("policy")}.groupBy{it.optString("policy")}.values
                    .filter{g->g.any{it.optDouble("maxMHz",Double.NaN).isFinite()}}
                    .sortedBy{g->g.maxOf{it.optDouble("maxMHz",0.0)}}
                val i=when(id){"little"->0;"middle"->if(groups.size>=3)1 else -1;"big"->if(groups.size>=4)groups.size-2 else -1;else->if(groups.size>=2)groups.size-1 else -1}
                f(groups.getOrNull(i)?.mapNotNull{it.optDouble("mhz",Double.NaN).takeIf{v->v.isFinite()&&freshCore(raw,it,"MHz",now)}}?.maxOrNull(),"MHz")
            }
            "coreUsage"->cores().sortedBy{it.optInt("id")}.take(8).joinToString("/"){f(it.optDouble("usage",Double.NaN).takeIf{v->v.isFinite()&&freshCore(raw,it,"Usage",now)})}.ifEmpty{"—"}
            "ramUsed","ramAvailable","swapUsed","zramMemory"->f(field("memory",id)?.times(1.073741824),"GB",1)
            "ramPercent"->{val t=field("memory","ramTotal");val u=field("memory","ramUsed");f(if(t!=null&&t>0&&u!=null)100*u/t else null,"%")}
            "memoryFrequency"->num("memory",unit="MHz")
            "batteryPercent"->num("battery",unit="%")
            "batteryC"->num("battery",unit="°C",digits=1)
            "batteryPowerW"->f(field("battery",id)?.let{-it},"W",1)
            "batteryMa"->num("battery",unit="mA")
            "batteryVoltage"->num("battery",unit="V",digits=2)
            "thermalStatus"->field("battery",id)?.toInt()?.let{listOf("None","Light","Moderate","Severe","Critical","Emergency","Shutdown").getOrNull(it)}?:"—"
            "rxKBps","txKBps"->f(field("network",id)?.div(1000),"MB/s",2)
            "connection"->raw["network"]?.takeIf{now-it.optLong("sampledAt",-1) in 0L..7000L}?.optJSONObject("values")?.optString(id)?.takeUnless{it=="null"||it.isBlank()}?:"—"
            else->"—"
        }
    }
}

internal data class HudStyle(val enabled:Boolean=false,val metrics:List<String> = HudPolicy.secondaryDefault,
    val layout:String="stacked",val size:Int=33,val opacity:Int=0,val color:String="white",val showMetricLabels:Boolean=true){
    fun json()=JSONObject().put("enabled",enabled).put("metrics",JSONArray(metrics)).put("layout",layout).put("size",size)
        .put("opacity",opacity).put("color",color).put("showMetricLabels",showMetricLabels)
    companion object {
        fun parse(j:JSONObject?,fallback:HudStyle=HudStyle()):HudStyle=if(j==null)fallback else HudStyle(
            j.optBoolean("enabled",fallback.enabled),HudPolicy.normalize(j.optJSONArray("metrics"),fallback.metrics),
            if(j.optString("layout",fallback.layout)=="pill")"pill" else "stacked",j.optInt("size",fallback.size).coerceIn(0,100),
            j.optInt("opacity",fallback.opacity).coerceIn(0,100),OverlayPolicy.normalizeColor(j.optString("color",fallback.color)),j.optBoolean("showMetricLabels",fallback.showMetricLabels))
    }
}
