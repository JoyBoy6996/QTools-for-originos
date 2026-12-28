package com.qtools.originos

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/** Stable IDs and geometry. No recording or privilege operations. */
internal object HudPolicy {
    val groups = linkedMapOf(
        "Performance" to listOf("fps","average","low","low5","frameTime","fpsGraph","frameGraph","refresh"),
        "CPU" to listOf("cpuUsage","cpuFrequency","little","middle","big","prime","coreUsage"),
        "GPU" to listOf("gpuUsage","gpuFrequency"),
        "Temperatures" to listOf("batteryC","cpuTemperature","gpuTemperature","ddrTemperature","cameraTemperature"),
        "Memory" to listOf("ramUsed","ramAvailable","ramPercent","swapUsed","zramMemory","memoryFrequency"),
        "Battery" to listOf("batteryPercent","batteryPowerW","batteryMa","batteryVoltage","thermalStatus"),
        "Network" to listOf("rxKBps","txKBps","connection"))
    val ids=groups.values.flatten().toSet()
    val labels=mapOf("fps" to "FPS","average" to "AVG","low" to "1%L","low5" to "5%L","frameTime" to "FT","refresh" to "Hz",
        "cpuUsage" to "CPU","cpuTemperature" to "CPU T","cpuFrequency" to "CPU MHz","little" to "LITTLE","middle" to "MID","big" to "BIG","prime" to "PRIME","coreUsage" to "CORES",
        "gpuUsage" to "GPU","gpuFrequency" to "GPU MHz","gpuTemperature" to "GPU T","ramUsed" to "RAM","ramAvailable" to "FREE","ramPercent" to "RAM %",
        "swapUsed" to "SWAP","zramMemory" to "ZRAM","memoryFrequency" to "DDR","batteryPercent" to "BAT","batteryC" to "TEMP","batteryPowerW" to "PWR",
        "batteryMa" to "mA","batteryVoltage" to "V","thermalStatus" to "THERM","rxKBps" to "NET↓","txKBps" to "NET↑","connection" to "NET")
    val graphs=setOf("fpsGraph","frameGraph")
    val mainIds=listOf("fps","average","low","cpuUsage","gpuUsage","ramPercent","batteryC","batteryPowerW","fpsGraph")
    val mainDefault=mainIds.filterNot{it in graphs}
    val secondaryDefault=listOf("batteryC","cpuTemperature","gpuTemperature","ddrTemperature","cameraTemperature")
    const val SECONDARY_LIMIT=10
    private val sensorPattern=Regex("sensor:[A-Za-z0-9_.:-]{1,80}")
    fun valid(id:String)=id in ids||sensorPattern.matches(id)
    fun normalize(raw:JSONArray?,fallback:List<String>):List<String> =
        (if(raw==null)fallback else (0 until minOf(raw.length(),128)).map{raw.optString(it)}).filter(::valid).distinct()
    fun mainMetrics(raw:JSONArray?,fallback:List<String>):List<String> {
        val migrated=normalize(raw,fallback).map{when(it){"cpuTemperature"->"cpuUsage";"gpuTemperature"->"gpuUsage";"ramUsed"->"ramPercent";else->it}}.toSet()
        return mainIds.filter{it in migrated}.ifEmpty{listOf("fps")}
    }
    fun secondaryMetrics(raw:JSONArray?,fallback:List<String>)=normalize(raw,fallback).take(SECONDARY_LIMIT).ifEmpty{secondaryDefault}
    fun requiredGroups(ids:Set<String>):Set<String> = buildSet {
        if(ids.any{it in groups.getValue("CPU")||it in groups.getValue("GPU")||(it in groups.getValue("Temperatures")&&it!="batteryC")||sensorPattern.matches(it)})add("processor")
        if(ids.any{it in groups.getValue("Memory")})add("memory")
        if(ids.any{it in groups.getValue("Battery")||it=="batteryC"})add("battery")
        if(ids.any{it in groups.getValue("Network")})add("network")
        if("refresh" in ids)add("display")
    }
    fun label(id:String,secondary:Boolean)=if(secondary)when(id){
        "cpuUsage"->"CPU%";"gpuUsage"->"GPU%";"cpuTemperature"->"CPU";"gpuTemperature"->"GPU";"batteryC"->"BAT";"ddrTemperature"->"DDR";"cameraTemperature"->"CAM";"batteryPercent"->"BAT%";"memoryFrequency"->"DDR MHz"
        else->if(sensorPattern.matches(id))id.removePrefix("sensor:").take(18) else labels[id]?:id
    }else when(id){"ramPercent"->"RAM";else->labels[id]?:id}
    fun cells(id:String,secondary:Boolean=false):Int=when(id){
        "fps","average","low","low5"->3
        "cpuUsage","gpuUsage"->if(secondary)4 else 10
        "ramPercent","batteryPercent"->4
        "cpuTemperature","gpuTemperature","batteryC","ddrTemperature","cameraTemperature"->7
        "coreUsage"->31;"connection"->16;"rxKBps","txKBps"->12;"batteryPowerW"->7
        else->if(sensorPattern.matches(id))7 else 9
    }
    // Display-only group: the two battery toggles remain independently selectable.
    const val BATTERY_GROUP="batteryGroup"
    const val MAIN_TEXT_SIZE=12f
    const val MAIN_FPS_SIZE=16f
    const val MAIN_LABEL_SIZE=11f
    const val MAIN_ROW_HEIGHT=22f
    const val MAIN_PADDING_X=8f
    const val MAIN_PADDING_Y=5f
    const val MAIN_SEPARATOR=10f
    const val MAIN_DIVIDER_HEIGHT=12f
    const val MAIN_LABEL_GAP=3f
    const val MAIN_MIN_HEIGHT=32f
    const val MAIN_MULTI_RADIUS=18f
    fun mainDisplayIds(metrics:List<String>):List<String> =
        if("batteryC" in metrics&&"batteryPowerW" in metrics)
            metrics.map{if(it=="batteryC")BATTERY_GROUP else it}.filterNot{it=="batteryPowerW"}
        else metrics
    fun mainLabel(id:String):String=when(id){
        "fps"->"FPS";"ramPercent"->"RAM";"batteryC",BATTERY_GROUP->"Battery"
        else->labels[id]?:id
    }
    // Stable compact slots: never resize the window on a digit transition.
    // Keep these fallback widths in sync with OverlayLayoutModel.ts.
    fun mainSlot(id:String,showLabels:Boolean):Float {
        val value=when(id){
            "fps"->31f
            "average","low"->25f
            "cpuUsage","gpuUsage"->64f
            "ramPercent"->30f
            "batteryC"->35f
            "batteryPowerW"->45f
            BATTERY_GROUP->81f
            else->0f
        }
        val label=if(!showLabels)0f else when(id){
            "fps"->20f;"average"->23f;"low"->20f
            "cpuUsage","gpuUsage"->23f;"ramPercent"->24f
            "batteryC",BATTERY_GROUP->36f
            "batteryPowerW"->23f
            else->0f
        }
        return value+label+(if(showLabels&&label>0)MAIN_LABEL_GAP else 0f)+MAIN_SEPARATOR
    }
    // Typical maximum stable values; unusually long readings are fitted
    // inside their own slot instead of expanding the window or clipping.
    fun mainWidthSample(id:String):String=when(id){
        "fps","average","low"->"999"
        "cpuUsage","gpuUsage"->"100% 180°C"
        "ramPercent"->"100%"
        "batteryC"->"180°C"
        "batteryPowerW"->"-300.0W"
        BATTERY_GROUP->"180°C -300.0W"
        else->""
    }
    fun mainRowWidth(row:List<String>,slot:(String)->Float):Float =
        (row.sumOf{slot(it).toDouble()}.toFloat()-if(row.isEmpty())0f else MAIN_SEPARATOR).coerceAtLeast(0f)
    fun mainRadius(width:Float,height:Float,layout:String,rowCount:Int,graphCount:Int):Float {
        val half=minOf(width,height).coerceAtLeast(0f)/2f
        return if(layout=="pill"&&rowCount==1&&graphCount==0)half else minOf(half,MAIN_MULTI_RADIUS)
    }
    fun rows(metrics:List<String>,layout:String,secondary:Boolean=false,maxWidth:Float=Float.MAX_VALUE,slot:(String)->Float={0f}):List<List<String>> {
        val raw=metrics.filterNot{it in graphs}
        if(secondary)return raw.map{listOf(it)}
        val selected=mainDisplayIds(raw)
        val ordered=if(layout=="stacked") listOf(listOf("fps","average","low"),listOf("cpuUsage","gpuUsage"),listOf("ramPercent","batteryC","batteryPowerW",BATTERY_GROUP)).map{r->r.filter{it in selected}} else listOf(selected)
        return ordered.flatMap{row->
            val result=mutableListOf<List<String>>();var current=mutableListOf<String>();var width=0f
            for(id in row){val next=slot(id);if(current.isNotEmpty()&&width+next>maxWidth){result.add(current);current=mutableListOf();width=0f};current.add(id);width+=next}
            if(current.isNotEmpty())result.add(current);result
        }
    }
    fun mainValue(id:String,live:JSONObject,raw:Map<String,JSONObject>,now:Long):String {
        fun read(metric:String)=value(metric,live,raw,now)
        fun batteryTemp():String=read("batteryC").removeSuffix("°C").toDoubleOrNull()
            ?.takeIf{it.isFinite()&&it in -40.0..180.0}?.let{String.format(Locale.US,"%.0f°C",it)}?:"—"
        return when(id){
            "fps","average","low"->OverlayPolicy.fpsText(read(id))
            "cpuUsage","gpuUsage"->read(id)+" "+read(if(id=="cpuUsage")"cpuTemperature" else "gpuTemperature")
            "batteryC"->batteryTemp()
            BATTERY_GROUP->batteryTemp()+" "+read("batteryPowerW")
            else->read(id)
        }
    }
    private fun freshCore(raw:Map<String,JSONObject>,core:JSONObject,suffix:String,now:Long):Boolean {
        val at=raw["processor"]?.optJSONObject("fieldSampledAt")?.optLong("core"+core.optInt("id")+suffix,-1L)?:-1L
        return core.opt("online")!=false&&at>=0&&now-at in 0L..4000L
    }
    fun value(id:String,live:JSONObject,raw:Map<String,JSONObject>,now:Long,preciseTemps:Boolean=false):String {
        fun field(group:String,key:String):Double? {
            val g=raw[group]?:return null
            val osInterval=key=="cpuUsage"&&g.optJSONObject("sources")?.optString(key)?.contains("dumpsys cpuinfo")==true
            val freshness=when{osInterval->7000L;group=="processor"->4000L;group=="memory"||group=="network"->PerformanceCadence.FAST_GROUP_FRESHNESS_MS;else->7000L}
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
            "cpuTemperature","gpuTemperature"->num("processor",unit="°C",digits=if(preciseTemps)1 else 0)
            "ddrTemperature","cameraTemperature"->f(sensorTemperature(id,raw,now),"°C",1)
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
            "connection"->raw["network"]?.takeIf{val at=it.optLong("sampledAt",-1);at>=0&&now-at in 0L..PerformanceCadence.FAST_GROUP_FRESHNESS_MS}?.optJSONObject("values")?.optString(id)?.takeUnless{it=="null"||it.isBlank()}?:"—"
            else->if(sensorPattern.matches(id))f(sensorTemperature(id,raw,now),"°C",1) else "—"
        }
    }
    private fun sensorTemperature(id:String,raw:Map<String,JSONObject>,now:Long):Double? {
        val sensors=raw["processor"]?.optJSONObject("values")?.optJSONArray("thermalSensors")?:return null
        return (0 until sensors.length()).mapNotNull{sensors.optJSONObject(it)}.filter{s->
            val name=s.optString("name")
            val tokens=name.lowercase(Locale.US).split(Regex("[^a-z0-9]+"))
            when(id){
                "ddrTemperature"->tokens.any{it.matches(Regex("(lp)?ddr[0-9]*|dram[0-9]*"))}
                "cameraTemperature"->tokens.any{it.matches(Regex("cam(era)?[0-9]*"))}
                else->name==id.removePrefix("sensor:")
            } && now-s.optLong("sampledAt",-10000L) in 0L..4000L
        }.mapNotNull{it.optDouble("c",Double.NaN).takeIf{v->v.isFinite()}}.maxOrNull()
    }
}

internal data class HudStyle(val enabled:Boolean=false,val metrics:List<String> = HudPolicy.secondaryDefault,
    val layout:String="stacked",val size:Int=33,val opacity:Int=55,val color:String="white",val showMetricLabels:Boolean=true){
    fun json()=JSONObject().put("enabled",enabled).put("metrics",JSONArray(metrics)).put("layout",layout).put("size",size)
        .put("opacity",opacity).put("color",color).put("showMetricLabels",showMetricLabels)
    companion object {
        fun parse(j:JSONObject?,fallback:HudStyle=HudStyle()):HudStyle=if(j==null)fallback else HudStyle(
            j.optBoolean("enabled",fallback.enabled),HudPolicy.secondaryMetrics(j.optJSONArray("metrics"),fallback.metrics),
            "stacked",j.optInt("size",fallback.size).coerceIn(0,100),
            j.optInt("opacity",fallback.opacity).coerceIn(0,100),OverlayPolicy.normalizeColor(j.optString("color",fallback.color)),true)
    }
}
