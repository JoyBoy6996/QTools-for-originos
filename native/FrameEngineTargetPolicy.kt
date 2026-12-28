package com.qtools.originos

/** Frame Engine only. Never changes the FPS monitor's selected rendering task. */
internal object FrameEngineTargetPolicy {
    data class Focus(val pkg:String?,val reason:String,val blocked:Boolean=false)
    private val record=Regex("""ActivityRecord\{[^}\n]*?\bu(\d+)\s+([\w.]+)/[^\s}]+""")
    private val secondaryDisplay=Regex("""(?:\bdisplayId=[1-9]\d*\b|\sd[1-9]\d*(?=\s|}|$))""")
    const val GRACE_MS=5000L
    fun parse(dump:String):Focus {
        if(dump.isBlank()||dump.contains("[line clipped]"))return Focus(null,"Incomplete activity dump")
        // In older dumps without a focused-root marker, the display-level
        // ResumedActivity is stronger evidence than per-task topResumedActivity.
        val global=Regex("""^\s*ResumedActivity\s*[:=]""")
        val local=Regex("""^\s*(?:topResumedActivity|mResumedActivity)\s*[:=]""")
        val root=Regex("""^\s*topDisplayFocusedRootTask\s*[:=]""")
        val lines=dump.lineSequence().toList()
        val input=if(lines.none{root.containsMatchIn(it)}&&lines.any{global.containsMatchIn(it)})
            lines.filterNot{local.containsMatchIn(it)}.joinToString("\n") else dump
        val observation=ForegroundParser.observation(input)
        if(observation.screenBlocked)return Focus(null,"Screen blocked",true)
        val pkg=observation.primaryPackage?:return Focus(null,"Focused rendering task unavailable")
        val rows=dump.lineSequence().filter{line->record.find(line)?.groupValues?.get(2)==pkg}.toList()
        if(rows.isEmpty())return Focus(null,"No activity record for focused package")
        if(rows.any{record.find(it)?.groupValues?.get(1)!="0"||secondaryDisplay.containsMatchIn(it)})
            return Focus(null,"Focused activity is not exclusively owner/default display",true)
        // Reject a selected task on a secondary display even if its activity
        // record omits the display field.
        val taskIds=rows.mapNotNull{Regex("""\bt(\d+)\b""").find(it)?.groupValues?.get(1)}.toSet()
        if(dump.lineSequence().any{line->
            val id=Regex("""^\s*\*?\s*Task\{[^}]*?#(\d+)\b""").find(line)?.groupValues?.get(1)
            id!=null&&id in taskIds&&secondaryDisplay.containsMatchIn(line)
        })return Focus(null,"Focused task is on a secondary display",true)
        return Focus(pkg,"Focused rendering task")
    }
    fun retainUnknown(now:Long,lastConfirmed:Long,identityValid:Boolean):Boolean=
        identityValid&&lastConfirmed>=0&&now>=lastConfirmed&&now-lastConfirmed<=GRACE_MS
    fun choosePid(candidates:List<Int>,previous:Int?):Int? {
        val unique=candidates.filter{it>1}.distinct()
        return if(previous!=null&&previous in unique)previous else unique.singleOrNull()
    }
    fun retryDelay(failures:Int):Long=when {
        failures<=1->5000L
        failures==2->10000L
        else->30000L
    }
}
