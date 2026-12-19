package com.qtools.originos

/** Only the descriptor, transaction numbers and resource map verified on this firmware. */
internal object CoreSyncPolicy {
    const val FINGERPRINT="iQOO/I2405i/I2405:17/CP2A.260605.016_V000L1/261119180321:user/release-keys"
    const val SERVICE="vendor.vivoperfservice"
    const val DESCRIPTOR="com.vivo.framework.vperf.IVivoPerfManager"
    const val EXPIRY_GRACE_MS=30_000L
    const val STOP_MARGIN_MS=10_000L
    const val MAX_HISTORY=100
    enum class Profile { Low, Medium, High }
    data class Resource(val name:String,val path:String,val opcode:Int,val low:Int,val medium:Int,val referenceMax:Int,val cores:String?=null){
        val cpu get()=cores!=null
        val minFile get()=path+if(cpu) "/scaling_min_freq" else "/min_freq"
        val maxFile get()=path+if(cpu) "/scaling_max_freq" else "/max_freq"
        val stepsFile get()=path+if(cpu) "/scaling_available_frequencies" else "/available_frequencies"
    }
    private const val CPU="/sys/devices/system/cpu/cpufreq/"
    private const val BUS="/sys/devices/system/cpu/bus_dcvs/"
    val resources=listOf(
        Resource("CPU 0–1",CPU+"policy0",1082130688,748800,1190400,1785600,"0 1"),
        Resource("CPU 2–4",CPU+"policy2",1082130432,1286400,1920000,2323200,"2 3 4"),
        Resource("CPU 5–6",CPU+"policy5",1082131200,1190400,1728000,2323200,"5 6"),
        Resource("CPU 7",CPU+"policy7",1082130944,1478400,1920000,1920000,"7"),
        Resource("DDR",BUS+"DDR/24091000.qcom,bwmon-ddr",1124319232,547000,1353600,4761600),
        Resource("LLCC",BUS+"LLCC/240b7400.qcom,bwmon-llcc",1099186176,533000,600000,1211200),
        Resource("DDR Gold",BUS+"DDR/soc:qcom,memlat:ddr:gold",1128824832,547000,1353600,4761600),
        Resource("DDR Prime",BUS+"DDR/soc:qcom,memlat:ddr:prime",1128808448,1353600,1353600,4761600),
        Resource("LLCC Gold",BUS+"LLCC/soc:qcom,memlat:llcc:gold",1128841216,533000,600000,1211200)
    )
    data class Bounds(val min:Int,val max:Int,val steps:List<Int> = emptyList()){
        init{require(min in 1..10_000_000&&max in min..10_000_000);require(steps.size<=512&&steps.all{it in 1..10_000_000})}
    }
    fun durationMs(minutes:Int):Long {
        require(minutes in 10..90&&minutes%5==0){"Choose a duration from 10 to 90 minutes"}
        return minutes*60_000L
    }
    fun number(raw:String):Int=raw.trim().takeIf{it.matches(Regex("[0-9]{1,8}"))}?.toIntOrNull()
        ?.takeIf{it in 1..10_000_000}?:error("Invalid frequency value")
    fun steps(raw:String):List<Int> = raw.trim().split(Regex("\\s+")).map(::number).distinct().sorted()
    fun target(r:Resource,b:Bounds,p:Profile):Int {
        // Ratios are calibrated independently for each resource; use the current
        // permitted cap and never extrapolate a Low/Medium request above the
        // tested reference target. Native CPU unit is integer MHz.
        val reference=when(p){Profile.Low->r.low;Profile.Medium->r.medium;Profile.High->r.referenceMax}
        val desired=if(p==Profile.High)b.max else minOf(reference,(b.max.toLong()*reference/r.referenceMax).toInt(),b.max)
        require(desired>0)
        val selected=if(b.steps.isEmpty())desired else b.steps.lastOrNull{it<=desired}
            ?:b.steps.firstOrNull{it<=b.max}?:error("No supported frequency step")
        check(selected in 1..b.max)
        check(!r.cpu||selected>=1000)
        return selected
    }
    fun targets(bounds:List<Bounds>,p:Profile):List<Int>{
        require(bounds.size==resources.size)
        return resources.zip(bounds).map{(r,b)->target(r,b,p)}
    }
    fun acquireArgs(minutes:Int,values:List<Int>):List<String>{
        require(values.size==resources.size&&values.all{it in 1..10_000_000})
        return listOf("/system/bin/service","call",SERVICE,"4","i32",durationMs(minutes).toString(),"i32",(resources.size*2).toString())+
            resources.zip(values).flatMap{(r,v)->listOf("i32",r.opcode.toString(),"i32",(if(r.cpu)v/1000 else v).also{require(it>0)}.toString())}
    }
    private val parcel=Regex("""^Result: Parcel\(\s*00000000\s+([0-9a-fA-F]{8})\s+'[^'\r\n]*'\s*\)\s*$""")
    private fun word(raw:String)=parcel.matchEntire(raw.trim())?.groupValues?.get(1)?.toLongOrNull(16)
    fun handle(raw:String):Int=word(raw)?.takeIf{it in 1..Int.MAX_VALUE.toLong()}?.toInt()?:error("Unknown acquisition result")
    fun released(raw:String)=word(raw)==0L
    fun releaseArgs(handle:Int):List<String>{
        require(handle>0)
        return listOf("/system/bin/service","call",SERVICE,"2","i32",handle.toString())
    }
    // A returned handle is never submitted close to its earliest possible
    // native expiry. A sleep or clock adjustment cannot extend this window.
    fun canRelease(nowElapsed:Long,startElapsed:Long,minutes:Int)=
        nowElapsed>=startElapsed&&nowElapsed-startElapsed<durationMs(minutes)-STOP_MARGIN_MS
    fun expectedExpiryReached(nowUptime:Long,latestUptime:Long)=nowUptime>=latestUptime
    /** Corroboration only, not proof of vendor-lock ownership. Compare the
     * observable raised floors; an independently reduced cap alone cannot corroborate expiry. */
    fun expiryEvidence(before:List<Int>,targets:List<Int>,observed:List<Bounds>):Boolean{
        if(before.size!=resources.size||targets.size!=resources.size||observed.size!=resources.size)return false
        val raised=targets.indices.filter{before[it]<targets[it]}
        return raised.isNotEmpty()&&raised.all{i->observed[i].min<minOf(targets[i],observed[i].max)}
    }
    fun pid(raw:String):Int?=Regex("""^(?:PID:\s*)?(\d+)$""").matchEntire(raw.trim())?.groupValues?.get(1)?.toIntOrNull()?.takeIf{it>1}
    fun thermal(raw:String):Int?=Regex("""(?m)^\s*Thermal Status:\s*([0-6])\s*$""").findAll(raw).map{it.groupValues[1].toInt()}.toList().singleOrNull()
}
