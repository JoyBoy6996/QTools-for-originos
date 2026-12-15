package com.qtools.originos

/** Toybox top provides per-core percentages from process counter deltas.
 * Discard the first frame, which may cover a shorter warm-up interval. */
internal object CpuAppsTopPolicy {
    data class Row(val pid:Int,val uid:Int,val name:String,val corePercent:Double)
    private val spaces=Regex("\\s+")
    fun parse(raw:String):List<Row>{
        var frames=0
        val rows=linkedMapOf<Int,Row>()
        for(line in raw.lineSequence()){
            val header=line.replace("["," ").replace("]"," ").trim().split(spaces)
            if(header==listOf("PID","UID","%CPU","NAME")||header==listOf("PID","UID","CPU%","NAME")){
                frames++;rows.clear();continue
            }
            if(frames<2)continue
            val fields=line.trim().split(spaces,limit=4)
            if(fields.size!=4)continue
            val pid=fields[0].toIntOrNull()?.takeIf{it>0}?:continue
            val uid=fields[1].toIntOrNull()?.takeIf{it>=0}?:continue
            val pct=fields[2].removeSuffix("%").toDoubleOrNull()?.takeIf{it.isFinite()&&it>=0}?:continue
            val name=fields[3].takeIf{it.isNotBlank()&&it.length<=256}?:continue
            rows.putIfAbsent(pid,Row(pid,uid,name,pct))
        }
        check(frames==2&&rows.isNotEmpty()){"Live CPU process accounting unavailable"}
        // A shell-only process listing must not masquerade as zero app activity.
        check(rows.values.any{it.uid in 10000..99999}){"App process visibility restricted"}
        return rows.values.toList()
    }
}
