package com.qtools.originos

/** ps RSS and meminfo PSS are in KiB. Do not confuse RSS and PSS sections. */
internal object RamProcessParser {
    data class Row(val pid:Int,val uid:Int?,val name:String,val rssKiB:Long?)
    private val spaces=Regex("\\s+")
    private val pssLine=Regex("^\\s*([0-9,]+)K:\\s+(.+?)\\s+\\(pid\\s+(\\d+)(?:\\s+[^)]*)?\\)(?:\\s+\\([^)]*\\))*\\s*$")
    fun parsePs(raw:String):List<Row>{
        val lines=raw.lineSequence().filter{it.isNotBlank()}.iterator()
        check(lines.hasNext()){"Empty process output"}
        check(lines.next().trim().split(spaces)==listOf("PID","UID","RSS","NAME")){"Unsupported ps columns"}
        val seen=HashSet<Int>()
        return lines.asSequence().mapNotNull{line->
            val fields=line.trim().split(spaces,limit=4)
            if(fields.size!=4)return@mapNotNull null
            val pid=fields[0].toIntOrNull()?.takeIf{it>0}?:return@mapNotNull null
            if(!seen.add(pid))return@mapNotNull null
            val uid=fields[1].toIntOrNull()?.takeIf{it>=0}
            val rss=fields[2].toLongOrNull()?.takeIf{it>=0&&it<=Long.MAX_VALUE/1024}
            val name=fields[3].take(256)
            if(name.isBlank())return@mapNotNull null
            Row(pid,uid,name,rss)
        }.toList().also{check(it.isNotEmpty()){"No readable process rows"}}
    }
    /** Android 14+ includes RSS before PSS. Match both PID and name. */
    fun parsePss(raw:String,rows:List<Row>):Map<Int,Long>{
        val byPid=rows.associateBy{it.pid}
        val result=HashMap<Int,Long>()
        var inPss=false
        for(line in raw.lineSequence()){
            val trimmed=line.trim()
            if(trimmed.startsWith("Total ")||trimmed.startsWith("Free RAM:")||trimmed.startsWith("Used RAM:")){
                inPss=trimmed=="Total PSS by process:"||trimmed=="Total PSS by OOM adjustment:"
                continue
            }
            if(!inPss)continue
            val m=pssLine.matchEntire(line)?:continue
            val pid=m.groupValues[3].toIntOrNull()?:continue
            if(byPid[pid]?.name!=m.groupValues[2])continue
            val value=m.groupValues[1].replace(",","").toLongOrNull()?.takeIf{it>=0&&it<=Long.MAX_VALUE/1024}?:continue
            result.putIfAbsent(pid,value)
        }
        return result
    }
}
