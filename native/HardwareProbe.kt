package com.qtools.originos

import org.json.JSONObject
import org.json.JSONArray
import java.io.File

internal interface HardwareFiles {
    fun read(path:String, maxChars:Int):String?
    fun names(path:String):List<String>
    fun canonical(path:String):String
}
internal object SystemHardwareFiles:HardwareFiles {
    override fun read(path:String,maxChars:Int):String? = File(path).bufferedReader().use { reader ->
        val buf=CharArray(1024);val result=StringBuilder()
        while(true){
            val n=reader.read(buf)
            if(n<0)break
            if(n==0)break
            if(result.length+n>maxChars)return@use null
            result.append(buf,0,n)
        }
        result.toString().trim().takeIf { it.isNotEmpty() }
    }
    override fun names(path:String)=File(path).list()?.sorted()?.take(256).orEmpty()
    override fun canonical(path:String)=File(path).canonicalPath
}

/** Read-only, bounded discovery. A missing or denied file never becomes a numeric zero. */
internal class HardwareProbe(private val clock: () -> Long, private val source: String, private val files:HardwareFiles=SystemHardwareFiles) {
    private data class Cached<T>(val at: Long, val value: T)
    private val directories = mutableMapOf<String,Cached<List<String>>>()
    private val static = mutableMapOf<String,Cached<String?>>()
    private val deniedUntil = mutableMapOf<String,Long>()
    private val missingUntil = mutableMapOf<String,Long>()
    private var lastCpu = emptyMap<String,HardwareMath.Cpu>()
    private var lastCpuAt = -1L
    private var cpuUsage = emptyMap<String,Double?>()
    private var lastDisk: Triple<String,HardwareMath.Disk,Long>? = null
    private var lastThermal: Cached<JSONArray>? = null
    private var lastGpuUsage: Cached<Pair<String,Double>>? = null
    private val cpuRoot = "/sys/devices/system/cpu"
    private val kgsl = "/sys/class/kgsl/kgsl-3d0"
    private val whitespace = Regex("\\s+")
    private fun read(path: String, maxChars: Int = 65536): String? {
        val now = clock()
        if ((deniedUntil[path] ?: -1L) > now || (missingUntil[path] ?: -1L) > now) return null
        return try {
            files.read(path,maxChars).also { if(it==null)missingUntil[path]=now+10000 }
        } catch (e: Exception) {
            if (e is SecurityException || e.message.orEmpty().contains("permission denied",true) || e.message.orEmpty().contains("EACCES",true) || e.message.orEmpty().contains("EPERM",true)) deniedUntil[path]=now+10000
            else missingUntil[path]=now+10000
            null
        }
    }
    private fun stable(path: String): String? {
        val old = static[path]; val now = clock()
        if(old != null && now-old.at < 30000) return old.value
        val v=read(path); static[path]=Cached(now,v); return v
    }
    private fun names(path: String): List<String> {
        val now=clock(); val old=directories[path]
        if(old!=null && now-old.at<15000) return old.value
        val v=try { files.names(path).sorted().take(256) } catch (_:Exception) { emptyList() }
        directories[path]=Cached(now,v); return v
    }
    private fun text(path: String): String? = stable(path)?.lineSequence()?.firstOrNull()?.trim()?.take(120)?.takeIf { it.isNotBlank() }
    private fun n(path: String, divisor: Double = 1.0, min: Double=0.0, max: Double=1e12, cached: Boolean=false): Double? =
        (if(cached) stable(path) else read(path))?.trim()?.toDoubleOrNull()?.div(divisor)?.takeIf { it.isFinite() && it in min..max }
    private inner class Result {
        val values=JSONObject(); val sources=JSONObject(); val status=JSONObject()
        fun put(key:String,value:Any?,paths:List<String> = emptyList(),waiting:Boolean=false,label:String?=null) {
            values.put(key,value?:JSONObject.NULL)
            if(value!=null) sources.put(key,label?:source)
            else status.put(key,when {
                waiting -> "Waiting for samples"
                paths.any { (deniedUntil[it]?:-1L)>clock() } -> "Permission denied"
                else -> "Not exposed or unreadable"
            })
        }
        val times=JSONObject()
        fun json():JSONObject {
            val at=clock()
            PerformanceSampleTimes.fillMissing(times,values,at)
            return JSONObject().put("values",values).put("sources",sources).put("status",status)
                .put("fieldSampledAt",times).put("sampledAt",at)
        }
    }
    @Synchronized fun collect(group:String, fallbackThermals:List<HardwareMath.Thermal> = emptyList(), skipGpuUsage:Boolean=false,fallbackAt:Long=0L): JSONObject {
        val r=Result()
        when(group) {
            "processor" -> processor(r,skipGpuUsage)
            "memory","storage" -> memory(r,group)
            "battery" -> battery(r)
            "display","network" -> Unit
            else -> error("Unknown hardware group")
        }
        if(group=="processor" || group=="battery") thermals(r,fallbackThermals,group,fallbackAt)
        return r.json()
    }
    private fun processor(r:Result,skipGpuUsage:Boolean) {
        val now=clock()
        val possible=HardwareMath.cpuIds(stable("$cpuRoot/possible"))
        val present=HardwareMath.cpuIds(stable("$cpuRoot/present"))
        val discovered=names(cpuRoot).mapNotNull { Regex("^cpu(\\d+)$").matchEntire(it)?.groupValues?.get(1)?.toIntOrNull() }.filter { it in 0..255 }
        val ids=(present.ifEmpty { possible }.ifEmpty { discovered }.ifEmpty { (0 until Runtime.getRuntime().availableProcessors().coerceIn(1,256)).toList() }).distinct().sorted()
        val onlineRaw=read("$cpuRoot/online")
        val online=HardwareMath.cpuIds(onlineRaw)
        val policies=names("$cpuRoot/cpufreq").filter { it.matches(Regex("policy\\d+")) }.associateWith { name ->
            stable("$cpuRoot/cpufreq/$name/related_cpus")?.trim()?.let { raw -> HardwareMath.cpuIds(raw.replace(whitespace,",")) }.orEmpty()
        }
        val countersPath="/proc/stat"
        if(lastCpuAt<0 || now-lastCpuAt>=900) {
            val counters=HardwareMath.cpuCounters(read(countersPath))
            cpuUsage=if(lastCpuAt>=0&&now-lastCpuAt<=15000) counters.mapValues { (id,v)->HardwareMath.usage(lastCpu[id],v) } else emptyMap()
            if(counters.containsKey("cpu")){lastCpu=counters;lastCpuAt=now}else{lastCpu=emptyMap();lastCpuAt=-1L}
        }
        r.put("cpuUsage",cpuUsage["cpu"],listOf(countersPath),waiting=lastCpu.containsKey("cpu")&&cpuUsage["cpu"]==null,label="$source · /proc/stat")
        if(cpuUsage["cpu"]!=null)r.times.put("cpuUsage",lastCpuAt)
        r.put("cpuCores",ids.size,label=if(present.isNotEmpty()||possible.isNotEmpty()||discovered.isNotEmpty()) "$source · CPU topology" else "$source · available processors")
        val cores=JSONArray()
        // Cache policy reads within one sample; shared policies must not be counted as separate physical clocks.
        val reads=mutableMapOf<String,String?>()
        fun sample(path:String):String? { if(!reads.containsKey(path)) reads[path]=read(path);return reads[path] }
        for(id in ids) {
            val policy=policies.entries.firstOrNull { id in it.value }?.key
            val base=policy?.let { "$cpuRoot/cpufreq/$it" } ?: "$cpuRoot/cpu$id/cpufreq"
            val per="$cpuRoot/cpu$id/cpufreq"
            val isOnline=when {
                onlineRaw!=null&&online.isNotEmpty() -> id in online
                else -> when(read("$cpuRoot/cpu$id/online")) {"0"->false;"1"->true;else->null}
            }
            val options=listOf("$base/cpuinfo_cur_freq","$per/cpuinfo_cur_freq","$base/scaling_cur_freq","$per/scaling_cur_freq").distinct()
            val chosen=if(isOnline==false) null else options.firstNotNullOfOrNull { path -> HardwareMath.frequency(sample(path),1000.0)?.let { path to it } }
            val minimum=listOf("$base/cpuinfo_min_freq","$per/cpuinfo_min_freq","$base/scaling_min_freq").firstNotNullOfOrNull { HardwareMath.frequency(stable(it),1000.0) }
            val maximum=listOf("$base/cpuinfo_max_freq","$per/cpuinfo_max_freq","$base/scaling_max_freq").firstNotNullOfOrNull { HardwareMath.frequency(stable(it),1000.0) }
            val core=JSONObject().put("id",id).put("online",isOnline?:JSONObject.NULL).put("mhz",chosen?.second?:JSONObject.NULL)
                .put("minMHz",minimum?:JSONObject.NULL).put("maxMHz",maximum?:JSONObject.NULL)
                .put("scalingMaxMHz",HardwareMath.frequency(sample("$base/scaling_max_freq"),1000.0)?:JSONObject.NULL)
                .put("usage",(if(isOnline==false) null else cpuUsage["cpu$id"])?:JSONObject.NULL)
                .put("policy",policy?:JSONObject.NULL)
                .put("source",chosen?.first?.let { "$source · "+if(it.endsWith("cpuinfo_cur_freq")) "hardware-reported" else "scaling driver" }?:JSONObject.NULL)
                .put("status",if(isOnline==false) "Offline" else if(chosen!=null) "Live" else if(options.any { (deniedUntil[it]?:-1L)>now }) "Permission denied" else "Not exposed or unreadable")
            if(!core.isNull("usage"))r.times.put("core"+id+"Usage",lastCpuAt)
            cores.put(core)
        }
        r.put("cores",cores)
        val frequencies=(0 until cores.length()).mapNotNull { cores.getJSONObject(it).optDouble("mhz",Double.NaN).takeIf(Double::isFinite) }
        r.put("cpuFrequency",frequencies.maxOrNull())
        val devfreq=names("/sys/class/devfreq").filter { (it.contains("gpu",true)||it.contains("kgsl",true)||it.contains("mali",true)) && listOf("bus","ddr","mem","bw","llcc","noc","interconnect").none { bad->it.contains(bad,true) } }.map { "/sys/class/devfreq/$it" }
        val freqPaths=(listOf("$kgsl/gpuclk","$kgsl/devfreq/cur_freq") + devfreq.map { "$it/cur_freq" }).distinct()
        val gpu=freqPaths.firstNotNullOfOrNull { path -> HardwareMath.frequency(read(path),1e6,true)?.let { path to it } }
            ?: HardwareMath.frequency(read("$kgsl/clock_mhz"),1.0,true)?.let { "$kgsl/clock_mhz" to it }
        r.put("gpuFrequency",gpu?.second,freqPaths+ "$kgsl/clock_mhz",label=gpu?.first?.let { "$source · "+it.substringAfterLast('/') })
        val maxPaths=listOf("$kgsl/max_gpuclk","$kgsl/devfreq/max_freq")+devfreq.map { "$it/max_freq" }
        r.put("gpuMaxFrequency",maxPaths.firstNotNullOfOrNull { HardwareMath.frequency(stable(it),1e6) },maxPaths)
        val minPaths=listOf("$kgsl/devfreq/min_freq")+devfreq.map { "$it/min_freq" }
        r.put("gpuMinFrequency",minPaths.firstNotNullOfOrNull { HardwareMath.frequency(stable(it),1e6) },minPaths)
        if(!skipGpuUsage) {
            val pct="$kgsl/gpu_busy_percentage"; val busy="$kgsl/gpubusy"
            val percentPaths=(listOf(pct,"$kgsl/devfreq/gpu_busy_percentage")+devfreq.map{"$it/gpu_busy_percentage"}).distinct()
            val busyPaths=(listOf(busy)+devfreq.map{"$it/gpubusy"}).distinct()
            val emptyWindows=mutableSetOf<String>()
            val util=percentPaths.firstNotNullOfOrNull{path->HardwareMath.percent(read(path))?.let{path to it}}
                ?:busyPaths.firstNotNullOfOrNull{path->
                    val raw=read(path)
                    if(raw?.trim()?.split(whitespace)==listOf("0","0"))emptyWindows.add(path)
                    HardwareMath.busy(raw)?.let{path to it}
                }
            val sampledAt=clock()
            if(util!=null)lastGpuUsage=Cached(sampledAt,util)
            // A competing KGSL reader can consume the interval. Only reuse a
            // recent sample from the same counter for an explicit empty window;
            // never conceal missing/denied/malformed data or refresh its age.
            val held=if(util==null)lastGpuUsage?.takeIf{
                it.value.first in emptyWindows&&sampledAt-it.at in 0L..3000L
            }else null
            val shown=util?:held?.value
            r.put("gpuUsage",shown?.second,percentPaths+busyPaths,label=shown?.first?.let {
                "$source · "+it.substringAfterLast('/')+if(held!=null)" (last valid sample)" else ""
            })
            if(held!=null)r.times.put("gpuUsage",held.at)
            if(util==null&&held==null)lastGpuUsage=null
        }
    }
    private fun thermals(r:Result,fallback:List<HardwareMath.Thermal>,group:String,fallbackAt:Long) {
        val now=clock()
        val old=lastThermal
        val sensors=if(old!=null&&now-old.at<1900) old.value else {
            val a=JSONArray()
            for(name in names("/sys/class/thermal").filter { it.matches(Regex("thermal_zone\\d+")) }.take(128)) {
                val path="/sys/class/thermal/$name"
                val type=text("$path/type")?:continue
                val c=HardwareMath.temp(read("$path/temp"),1000.0)?:continue
                // Classify only explicitly named CPU/GPU sensors; do not guess anonymous tsens.
                val kind=when {
                    type.contains("gpu",true) -> "GPU"
                    type.contains("cpu",true) -> "CPU"
                    type.contains("battery",true)||type.equals("batt",true) -> "Battery"
                    else -> "Other"
                }
                a.put(JSONObject().put("name",type).put("kind",kind).put("c",c).put("sampledAt",now).put("source","$source · $name"))
            }
            lastThermal=Cached(now,a);a
        }
        val all=JSONArray(sensors.toString())
        for(t in fallback) {
            val kind=when(t.type){0->"CPU";1->"GPU";2->"Battery";3->"Skin";else->"Other"}
            all.put(JSONObject().put("name",t.name).put("kind",kind).put("c",t.c).put("source","Shizuku · thermal HAL").put("sampledAt",fallbackAt.takeIf{it>0}?:now))
        }
        r.put("thermalSensors",all)
        fun maxTemp(kind:String)= (0 until all.length()).map { all.getJSONObject(it) }.filter { it.optString("kind")==kind }.maxByOrNull { it.optDouble("c") }
        for((key,kind) in listOf("cpuTemperature" to "CPU","gpuTemperature" to "GPU")) {
            val v=maxTemp(kind)
            val paths=names("/sys/class/thermal").filter { it.matches(Regex("thermal_zone\\d+")) }.take(128).flatMap { listOf("/sys/class/thermal/$it/type","/sys/class/thermal/$it/temp") }
            r.put(key,v?.optDouble("c"),paths,label=v?.optString("source")?.let { "$it · hottest named $kind sensor" })
            if(v!=null)r.times.put(key,v.optLong("sampledAt",lastThermal?.at?:now))
        }
    }
    private fun memory(r:Result,group:String) {
        val path="/proc/meminfo"
        if(group=="memory") {
            val m=HardwareMath.meminfo(read(path))
            for((key,field) in listOf("ramPhysical" to "MemTotal","ramAvailable" to "MemAvailable","ramCached" to "Cached","ramBuffers" to "Buffers","swapTotal" to "SwapTotal","swapFree" to "SwapFree","ramReclaimable" to "SReclaimable","ramActive" to "Active","ramInactive" to "Inactive")) r.put(key,HardwareMath.gib(m[field]),listOf(path),label="$source · /proc/meminfo")
            val total=m["SwapTotal"];val free=m["SwapFree"]
            r.put("swapUsed",if(total!=null&&free!=null&&free<=total) HardwareMath.gib(total-free) else null,listOf(path))
            val zram=names("/sys/block").filter { it.matches(Regex("zram\\d+")) }
            val stats=zram.mapNotNull { dev -> read("/sys/block/$dev/mm_stat")?.split(whitespace)?.take(3)?.mapNotNull { it.toLongOrNull() }?.takeIf { it.size==3&&it.all { v->v>=0 } } }
            if(zram.isNotEmpty()&&stats.size==zram.size) {
                r.put("zramOriginal",stats.sumOf { it[0] }/1073741824.0)
                r.put("zramCompressed",stats.sumOf { it[1] }/1073741824.0)
                r.put("zramMemory",stats.sumOf { it[2] }/1073741824.0)
            } else for(k in listOf("zramOriginal","zramCompressed","zramMemory")) r.put(k,null,zram.map { "/sys/block/$it/mm_stat" })
            val pressure=read("/proc/pressure/memory")?.lineSequence()?.firstOrNull { it.startsWith("some ") }?.let { Regex("avg10=([0-9.]+)").find(it)?.groupValues?.get(1) }
            r.put("memoryPressure",HardwareMath.percent(pressure),listOf("/proc/pressure/memory"))
            // Vendor values are exposed as strings only; no model-based guesses.
            val ramTypePaths=listOf("/sys/devices/system/memory/ddr_type","/sys/class/ddr/ddr_type","/proc/ddr_type")
            r.put("ramType",ramTypePaths.firstNotNullOfOrNull { text(it)?.takeIf { v->v.matches(Regex("(?i)(LP)?DDR[2-6][A-Z0-9 -]*")) } },ramTypePaths)
            val ddrPaths=names("/sys/class/devfreq").filter { it.matches(Regex("(?i)(.*[._-])?ddr([._-].*)?")) }.map { "/sys/class/devfreq/$it/cur_freq" }
            r.put("memoryFrequency",ddrPaths.firstNotNullOfOrNull { HardwareMath.frequency(read(it),1e6) },ddrPaths)
        } else {
            val mountPath="/proc/mounts"
            val mount=read(mountPath,262144)?.lineSequence()?.map { it.split(whitespace) }?.firstOrNull { it.size>=3&&it[1]=="/data" }
            val infoPath="/proc/self/mountinfo"
            val info=HardwareMath.mountData(read(infoPath,262144))
            r.put("fileSystem",info?.fs?:mount?.get(2),listOf(mountPath,infoPath))
            val byId=info?.device?.let { id -> try { File(files.canonical("/sys/dev/block/$id")).name } catch(_:Exception){null} }?.takeIf { it.matches(Regex("[A-Za-z0-9_-]{1,64}")) }
            val byPath=mount?.get(0)?.let { pathValue -> try { File(files.canonical(pathValue)).name } catch(_:Exception) { null } }?.takeIf { it.matches(Regex("[A-Za-z0-9_-]{1,64}")) }
            val block=byId?:byPath?:info?.device
            r.put("dataDevice",block,listOf(mountPath,infoPath))
            val diskPath=info?.device?.let { "/sys/dev/block/$it/stat" }?:block?.let { "/sys/class/block/$it/stat" }
            val disk=diskPath?.let { HardwareMath.disk(read(it)) }?:HardwareMath.diskStats(read("/proc/diskstats",262144),info?.device,block)
            val old=lastDisk;val now=clock()
            lastDisk=if(block!=null&&disk!=null) Triple(block,disk,now) else null
            val usable=old!=null&&disk!=null&&old.first==block&&now-old.third in 1..PerformanceCadence.DISK_MAX_GAP_MS
            r.put("diskReadMiBs",if(usable) HardwareMath.rate(old!!.second.read,disk!!.read,now-old.third) else null,listOfNotNull(diskPath,"/proc/diskstats"),waiting=disk!=null)
            r.put("diskWriteMiBs",if(usable) HardwareMath.rate(old!!.second.write,disk!!.write,now-old.third) else null,listOfNotNull(diskPath),waiting=disk!=null)
            // Follow device-mapper slaves to the backing block; do not sum parent and child I/O.
            fun leaves(dev:String,depth:Int,seen:MutableSet<String>):List<String> {
                if(depth>5||!seen.add(dev))return emptyList()
                val slaves=names("/sys/class/block/$dev/slaves").filter { it.matches(Regex("[A-Za-z0-9_-]{1,64}")) }
                if(slaves.isNotEmpty())return slaves.flatMap { leaves(it,depth+1,seen) }
                val parent=if(stable("/sys/class/block/$dev/partition")!=null) try { File(files.canonical("/sys/class/block/$dev")).parentFile?.name } catch(_:Exception){null} else null
                return listOf(parent?.takeIf { it.matches(Regex("[A-Za-z0-9_-]{1,64}")) }?:dev)
            }
            val physical=block?.takeIf { it.matches(Regex("[A-Za-z0-9_-]{1,64}")) }?.let { leaves(it,0,mutableSetOf()).distinct().singleOrNull() }?.takeUnless { it.startsWith("dm-")||it.startsWith("loop")||it.startsWith("zram") }
            val root=physical?.let { "/sys/class/block/$it" }
            r.put("storageModel",root?.let { text("$it/device/model") },listOfNotNull(root?.let { "$it/device/model" }))
            r.put("storageVendor",root?.let { text("$it/device/vendor")?:text("$it/device/manfid") },listOfNotNull(root?.let { "$it/device/vendor" }))
            val devicePath=root?.let { try { files.canonical("$it/device") } catch(_:Exception) { null } }
            val technology=when {
                devicePath?.contains("ufshc",true)==true||devicePath?.contains("ufs",true)==true -> "UFS"
                physical?.startsWith("mmcblk")==true -> "MMC"
                physical?.startsWith("nvme")==true -> "NVMe"
                else -> null
            }
            r.put("storageTechnology",technology)
            r.put("storageBackingDevice",physical)
            r.put("storageBackingGiB",root?.let { n("$it/size",2097152.0,0.0,100000.0,true) },listOfNotNull(root?.let { "$it/size" }))
            // UFS descriptors use raw JEDEC health codes, not a guessed remaining-life percentage.
            val ufsHost=if(technology=="UFS"&&devicePath!=null) generateSequence(File(devicePath)) { it.parentFile }.take(12).firstOrNull { it.name.contains("ufshc",true)||it.name.endsWith(".ufs") } else null
            val descriptor=ufsHost?.let { File(it,"health_descriptor").path }
            val version=ufsHost?.let { File(it,"device_descriptor/specification_version").path }
            r.put("storageSpecCode",version?.let { text(it)?.takeIf { v->v.matches(Regex("(?i)(0x[0-9a-f]{1,4}|[0-9]{1,5})")) } },listOfNotNull(version))
            for((key,file) in listOf("storageLifeA" to "life_time_estimation_a","storageLifeB" to "life_time_estimation_b","storagePreEol" to "eol_info")) {
                val raw=descriptor?.let { text("$it/$file") }?.takeIf { it.matches(Regex("(?i)(0x[0-9a-f]{1,2}|[0-9]{1,3})")) }
                r.put(key,raw,listOfNotNull(descriptor?.let { "$it/$file" }))
            }
        }
    }
    private fun battery(r:Result) {
        val base="/sys/class/power_supply/battery"
        val candidates=(listOf(base)+names("/sys/class/power_supply").filter { it!="battery" }.map { "/sys/class/power_supply/$it" }.filter { text("$it/type").equals("Battery",true) }).distinct()
        // Pair full/design from the same supply. Never double a cell's capacity.
        val paired=candidates.firstNotNullOfOrNull { supply ->
            val full=n("$supply/charge_full",1000.0,1.0,100000.0,true)
            val design=n("$supply/charge_full_design",1000.0,1.0,100000.0,true)
            if(full!=null&&design!=null) Triple(supply,full,design) else null
        }
        val supply=paired?.first?:candidates.firstOrNull { text("$it/type")=="Battery" }?:base
        r.put("batteryDesignMah",paired?.third?:n("$supply/charge_full_design",1000.0,1.0,100000.0,true),candidates.map { "$it/charge_full_design" },label="$source · "+supply.substringAfterLast('/'))
        r.put("batteryFullMah",paired?.second?:n("$supply/charge_full",1000.0,1.0,100000.0,true),candidates.map { "$it/charge_full" },label="$source · "+supply.substringAfterLast('/'))
        r.put("batteryHealthPercent",HardwareMath.health(paired?.second,paired?.third),candidates.flatMap { listOf("$it/charge_full","$it/charge_full_design") },label="$source · same-supply capacity ratio")
        val cycles=candidates.firstNotNullOfOrNull { path -> n("$path/cycle_count",1.0,0.0,100000.0,true)?.takeIf { it%1==0.0 }?.let { path to it } }
        r.put("batteryCycles",cycles?.second,candidates.map { "$it/cycle_count" },label=cycles?.first?.let { "$source · "+it.substringAfterLast('/') })
        r.put("batteryChargeMah",n("$supply/charge_now",1000.0,0.0,100000.0),listOf("$supply/charge_now"))
        r.put("batteryTechnology",text("$supply/technology"),listOf("$supply/technology"))
        r.put("batterySupply",supply.substringAfterLast('/'))
        r.put("batteryMaxVoltage",n("$supply/voltage_max_design",1e6,1.0,20.0,true),listOf("$supply/voltage_max_design"))
        // Dynamic fallback only from the system battery supply, not an unrelated cell.
        val batteryVoltage=n("$base/voltage_now",1e6,1.0,20.0)
        val batteryCurrent=n("$base/current_now",1000.0,-30000.0,30000.0)
        r.put("batteryC",HardwareMath.temp(read("$base/temp"),10.0),listOf("$base/temp"))
        r.put("batteryPercent",n("$base/capacity",1.0,0.0,100.0),listOf("$base/capacity"))
        r.put("batteryVoltage",batteryVoltage,listOf("$base/voltage_now"))
        r.put("batteryMa",batteryCurrent,listOf("$base/current_now"))
        r.put("batteryPowerW",if(batteryVoltage!=null&&batteryCurrent!=null)batteryVoltage*batteryCurrent/1000 else null,listOf("$base/voltage_now","$base/current_now"),label="$source · same-supply voltage × current")
        r.put("batteryCurrentAverageMa",n("$base/current_avg",1000.0,-30000.0,30000.0),listOf("$base/current_avg"))
        val batteryStatus=read("$base/status")?.takeIf { it in setOf("Charging","Discharging","Full","Not charging","Unknown") }
        r.put("batteryStatus",batteryStatus,listOf("$base/status"))
        // Capacity used by hourly drain must be from the same system battery as current_now,
        // even when the health pair above was found on a different cell. Reuse the static cache.
        val baseFull=n("$base/charge_full",1000.0,1.0,100000.0,true)
        r.put("batteryDrainRatePctH",HourlyDrain.rate(batteryCurrent,baseFull,batteryStatus),
            listOf("$base/current_now","$base/charge_full"),label="$source · same-supply current / full capacity")
    }
}
