package com.qtools.originos

/** Android reports process CPU as a percentage of one logical core, possibly >100%.
 * Normalize by present logical cores, not clock frequency or aggregate CPU busy time.
 * Only currently identifiable processes are attributed to installed owner-profile apps. */
internal object CpuAppsPolicy {
    data class ProcessCpu(val pid:Int,val name:String,val corePercent:Double)
    data class Sample(val intervalMs:Long,val ageMs:Long,val processes:List<ProcessCpu>)
    data class App(val pkg:String,val uid:Int)
    data class Usage(val pkg:String,val percent:Double)
    private val header=Regex("""^\s*CPU usage from (\d{1,12})ms to (-?\d{1,12})ms (ago|later)\b.*$""")
    private val process=Regex("""^\s*([+-]?)\s*(\d+(?:\.\d+)?)%\s+(\d+)/(.{1,256}?):\s+.*$""")
    private val total=Regex("""^\s*\d+(?:\.\d+)?%\s+TOTAL:\s+.*$""")
    fun parse(raw:String,allowHistorical:Boolean=false):Sample{
        val lines=raw.lineSequence()
        val window=lines.mapNotNull{header.matchEntire(it)}.firstOrNull()?:error("CPU accounting interval unavailable")
        val first=window.groupValues[1].toLongOrNull()?:error("Invalid CPU interval")
        val last=window.groupValues[2].toLongOrNull()?:error("Invalid CPU interval")
        // AOSP prints either relative-to-reference "ago" or "later". The reference
        // can precede the end of a completed sample; a negative age is then normal.
        val ago=window.groupValues[3]=="ago"
        val from=if(ago)first else -first
        val to=if(ago)last else -last
        val maxWindow=if(allowHistorical)600000L else 120000L
        val maxAge=if(allowHistorical)300000L else 15000L
        check(from>to&&from-to<=maxWindow&&to in -maxWindow..maxAge){"CPU accounting interval unavailable or too old"}
        check(raw.lineSequence().any{total.matches(it)}){"Incomplete CPU accounting output"}
        val seen=HashSet<Int>()
        val rows=raw.lineSequence().mapNotNull{line->
            val m=process.matchEntire(line)?:return@mapNotNull null
            if(m.groupValues[1]=="-")return@mapNotNull null
            val pct=m.groupValues[2].toDoubleOrNull()?.takeIf{it.isFinite()&&it>0}?:return@mapNotNull null
            val pid=m.groupValues[3].toIntOrNull()?.takeIf{it>0}?:return@mapNotNull null
            val name=m.groupValues[4]
            if(!seen.add(pid))return@mapNotNull null
            ProcessCpu(pid,name,pct)
        }.toList()
        return Sample(from-to,to.coerceAtLeast(0L),rows)
    }
    fun aggregate(sample:Sample,ps:List<RamProcessParser.Row>,apps:List<App>,cores:Int):List<Usage>{
        require(cores in 1..256)
        val byPid=ps.associateBy{it.pid}
        val byPackage=apps.associateBy{it.pkg}
        val byUid=apps.groupBy{it.uid}
        val sums=HashMap<String,Double>()
        for(row in sample.processes){
            val live=byPid[row.pid]?.takeIf{it.name==row.name}?:continue
            val uid=live.uid?.takeIf{it in 0..99999}?:continue
            // Reject impossible individual measurements rather than clamping.
            if(row.corePercent>100.0*cores)continue
            val exact=byPackage[row.name.substringBefore(':')]?.takeIf{it.uid==uid}
            val app=exact?:if(uid>=10000)byUid[uid]?.singleOrNull()else null
            if(app!=null)sums[app.pkg]=(sums[app.pkg]?:0.0)+row.corePercent/cores
        }
        return sums.mapNotNull{(pkg,pct)->pct.takeIf{it.isFinite()&&it>0&&it<=100.0}?.let{Usage(pkg,it)}}
            .sortedWith(compareByDescending<Usage>{it.percent}.thenBy{it.pkg})
    }
}
