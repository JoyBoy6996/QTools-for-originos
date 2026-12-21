package com.qtools.originos

/** Only the descriptor, transaction numbers and resource map verified on this firmware. */
internal object CoreSyncPolicy {
    const val FINGERPRINT="iQOO/I2405i/I2405:17/CP2A.260605.016_V000L1/261119180321:user/release-keys"
    const val NEO9_FINGERPRINT="iQOO/I2304T/I2304:16/BP2A.250605.031.A3/compiler260720100839:user/release-keys"
    const val TEST_MS=10_000L
    const val SERVICE="vendor.vivoperfservice"
    const val DESCRIPTOR="com.vivo.framework.vperf.IVivoPerfManager"
    const val EXPIRY_GRACE_MS=30_000L
    const val STOP_MARGIN_MS=10_000L
    const val MAX_HISTORY=100
    /** Only idle journals or requests from a verified different boot can be discarded. */
    fun canResetForeignJournal(boot:String,sessionBoot:String?,probeBoot:String?):Boolean {
        val id=Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
        if(!id.matches(boot))return false
        return listOfNotNull(sessionBoot,probeBoot).all{id.matches(it)&&it!=boot}
    }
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
    // Only empirically identified mappings are eligible for the timed probe.
    // Neo 9 Pro's other opcodes have not been verified; never infer them by index.
    val neo9Resources=listOf(Resource("CPU 3–6",CPU+"policy3",1082130432,1,1,1,"3 4 5 6"))
    fun candidates(fingerprint:String):List<Resource> = when(fingerprint){
        FINGERPRINT->resources
        NEO9_FINGERPRINT->neo9Resources
        else->emptyList()
    }
    fun resolve(fingerprint:String,paths:List<String>):List<Resource>{
        require(paths.isNotEmpty()&&paths.distinct().size==paths.size)
        val known=candidates(fingerprint).associateBy{it.path}
        return paths.map{known[it]?:error("Unverified CoreSync resource")}
    }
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
        val desired=when {
            p==Profile.High->b.max
            r.cpu->(b.max.toLong()*(if(p==Profile.Low)40 else 70)/100).toInt()
            else->{val reference=if(p==Profile.Low)r.low else r.medium
                minOf(reference,(b.max.toLong()*reference/r.referenceMax).toInt(),b.max)}
        }.coerceIn(1,b.max)
        val available=b.steps.filter{it in 1..b.max}
        val selected=if(available.isEmpty()){
            check(!r.cpu){"CPU frequency steps unavailable"}
            desired
        } else available.lastOrNull{it<=desired}?:available.first()
        check(selected in 1..b.max)
        return selected
    }
    fun targets(map:List<Resource>,bounds:List<Bounds>,p:Profile):List<Int>{
        require(map.isNotEmpty()&&bounds.size==map.size)
        return map.zip(bounds).map{(r,b)->target(r,b,p)}
    }
    fun testTarget(r:Resource,b:Bounds):Int?{
        // Modest observable raise, no max-frequency stress test.
        val cap=(b.max.toLong()*70/100).toInt()
        val next=b.steps.filter{it>b.min&&it<=cap}.minOrNull()
        if(next!=null)return next
        if(r.cpu||b.steps.isNotEmpty())return null
        return listOf(r.low,r.medium).firstOrNull{it>b.min&&it<=cap}
    }
    fun acquireArgs(map:List<Resource>,duration:Long,values:List<Int>):List<String>{
        require(duration==TEST_MS||duration in 600_000L..5_400_000L&&duration%300_000L==0L)
        require(map.isNotEmpty()&&map.size==values.size&&map.map{it.opcode}.distinct().size==map.size)
        require(map.all{it in resources||it in neo9Resources}&&values.all{it in 1..10_000_000})
        return listOf("/system/bin/service","call",SERVICE,"4","i32",duration.toString(),"i32",(map.size*2).toString())+
            map.zip(values).flatMap{(r,v)->listOf("i32",r.opcode.toString(),"i32",(if(r.cpu)v/1000 else v).also{require(it>0)}.toString())}
    }
    fun recovered(before:List<Int>,after:List<Bounds>):Boolean =
        before.isNotEmpty()&&before.size==after.size&&before.indices.all{after[it].min<=before[it]&&after[it].max>=before[it]}
    fun responsive(before:List<Int>,requested:List<Int>,active:List<Bounds>):List<Int>{
        require(before.size==requested.size&&before.size==active.size)
        return before.indices.filter{requested[it]>before[it]&&active[it].min>=requested[it]&&active[it].min<=active[it].max}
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
        if(before.isEmpty()||targets.size!=before.size||observed.size!=before.size)return false
        val raised=targets.indices.filter{before[it]<targets[it]}
        return raised.isNotEmpty()&&raised.all{i->observed[i].min<minOf(targets[i],observed[i].max)}
    }
    fun pid(raw:String):Int?=Regex("""^(?:PID:\s*)?(\d+)$""").matchEntire(raw.trim())?.groupValues?.get(1)?.toIntOrNull()?.takeIf{it>1}
}
