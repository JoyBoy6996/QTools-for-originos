package com.qtools.originos

/** Read-only parsers for explicitly labelled Android and Linux memory data. */
internal object RamDiagnosticsPolicy {
    data class Swap(val totalKiB:Long,val usedKiB:Long)
    data class Zram(val physicalKiB:Long,val logicalKiB:Long,val totalKiB:Long)
    private fun number(raw:String)=raw.replace(",","").toLongOrNull()?.takeIf{it>=0&&it<=Long.MAX_VALUE/1024}
    private fun field(raw:String,key:String):Long?{
        val lines=raw.lineSequence().filter{it.startsWith(key+":")}.toList()
        if(lines.size!=1)return null
        val match=Regex("^"+Regex.escape(key)+":\\s+(\\d+)\\s+kB\\s*$").matchEntire(lines.single())?:return null
        return number(match.groupValues[1])
    }
    fun swap(raw:String):Swap?{
        val total=field(raw,"SwapTotal")?:return null
        val free=field(raw,"SwapFree")?:return null
        if(free>total)return null
        return Swap(total,total-free)
    }
    private val zram=Regex("^\\s*ZRAM:\\s+([0-9,]+)K physical used for ([0-9,]+)K in swap \\(([0-9,]+)K total swap\\)\\s*$")
    fun zram(raw:String):Zram?{
        val lines=raw.lineSequence().filter{it.trimStart().startsWith("ZRAM:")}.toList()
        if(lines.size!=1)return null
        val m=zram.matchEntire(lines.single())?:return null
        val p=number(m.groupValues[1])?:return null
        val l=number(m.groupValues[2])?:return null
        val t=number(m.groupValues[3])?:return null
        if(l>t)return null
        return Zram(p,l,t)
    }
    fun factor(raw:String):String?=raw.trim().takeIf{it in setOf("NORMAL","MODERATE","LOW","CRITICAL")}
    fun vmstat(raw:String):Map<String,Long>{
        val result=mutableMapOf<String,Long>()
        val keys=setOf("pswpin","pswpout","pgmajfault","oom_kill")
        for(key in keys){
            val matches=raw.lineSequence().map{it.trim().split(Regex("\\s+"))}.filter{it.firstOrNull()==key}.toList()
            val fields=matches.singleOrNull()?:continue
            if(fields.size!=2)continue
            val value=fields[1].toLongOrNull()?.takeIf{it>=0}?:continue
            result[key]=value
        }
        return result
    }
}
