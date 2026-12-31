package com.qtools.originos

/** Fixed, empirically tested resource maps; firmware is cache metadata, not device eligibility. */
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
    enum class Profile { Low, Medium, High, Max } // legacy names are journal/history only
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
    val iqoo15Resources=listOf(
        Resource("CPU 0–5",CPU+"policy0",0x40800000,1,1,2361600,"0 1 2 3 4 5"),
        Resource("CPU 6–7",CPU+"policy6",0x40800200,1,1,2438400,"6 7"),
        Resource("DDR",BUS+"DDR/31091000.qcom,bwmon-ddr",0x4303C000,1,1,3187000),
        Resource("LLCC Gold BWMON",BUS+"LLCC/310b3400.qcom,bwmon-llcc-gold",0x41864000,1,1,806000),
        Resource("LLCC Prime BWMON",BUS+"LLCC/310b7400.qcom,bwmon-llcc-prime",0x41844000,1,1,806000),
        Resource("DDR Gold",BUS+"DDR/soc:qcom,memlat:ddr:gold",0x43488000,1,1,5333000),
        Resource("DDR Prime",BUS+"DDR/soc:qcom,memlat:ddr:prime",0x43484000,1,1,5333000),
        Resource("LLCC Gold",BUS+"LLCC/soc:qcom,memlat:llcc:gold",0x4348C000,1,1,1350000)
    )
    // Older Neo 9 Pro journals may still need decoding to safely finish a session.
    private val neo9Resources=listOf(Resource("CPU 3–6",CPU+"policy3",1082130432,1,1,1,"3 4 5 6"))
    fun deviceId(model:String,soc:String,platform:String):String?=when{
        model=="I2405"&&soc.equals("SM8735",true)&&platform.equals("sun",true)->"neo10"
        model=="I2501"&&soc.equals("SM8850",true)&&platform.equals("canoe",true)->"iqoo15"
        else->null
    }
    fun candidates(deviceId:String?):List<Resource> = when(deviceId){
        "neo10"->resources
        "iqoo15"->iqoo15Resources
        else->emptyList()
    }
    fun resolveRecord(deviceId:String?,fingerprint:String,paths:List<String>):List<Resource>{
        require(paths.isNotEmpty()&&paths.distinct().size==paths.size)
        // Old records used exact fingerprints and had no hardware ID. Never use
        // legacy mappings to authorize a new acquisition.
        val map=if(deviceId!=null)candidates(deviceId) else when(fingerprint){
            FINGERPRINT->resources
            NEO9_FINGERPRINT->neo9Resources
            else->emptyList()
        }
        val known=map.associateBy{it.path}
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
    fun target(r:Resource,b:Bounds):Int{
        val available=b.steps.filter{it in b.min..b.max}
        if(r.cpu)check(available.isNotEmpty()){ "CPU frequency steps unavailable" }
        return if(available.isEmpty())b.max else available.max()
    }
    fun targets(map:List<Resource>,bounds:List<Bounds>):List<Int>{
        require(map.isNotEmpty()&&bounds.size==map.size)
        return map.zip(bounds).map{(r,b)->target(r,b)}
    }
    fun testTarget(r:Resource,b:Bounds):Int?=target(r,b).takeIf{it>b.min}
    fun locksObserved(targets:List<Int>,active:List<Bounds>):Boolean =
        targets.isNotEmpty()&&targets.size==active.size&&targets.indices.all{active[it].min>=targets[it]&&active[it].min<=active[it].max}
    fun acquireArgs(map:List<Resource>,duration:Long,values:List<Int>):List<String>{
        require(duration==TEST_MS||duration in 600_000L..5_400_000L&&duration%300_000L==0L)
        require(map.isNotEmpty()&&map.size==values.size&&map.map{it.opcode}.distinct().size==map.size)
        require(map.all{it in resources||it in iqoo15Resources}&&values.all{it in 1..10_000_000})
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
