package com.qtools.originos

/** A direct dump must resemble the legacy output; an error is never FPS data. */
internal object PerformanceDumpPolicy {
    private val errors=Regex("(?im)^\\s*(Permission Denial|Permission denied|SecurityException|Error:|Exception:|Can't find service)")
    fun latency(raw:String):Boolean {
        if(errors.containsMatchIn(raw))return false
        val lines=raw.lineSequence().iterator()
        if(!lines.hasNext()||(lines.next().trim().toLongOrNull()?:0L)<=0L)return false
        while(lines.hasNext()){
            val t=java.util.StringTokenizer(lines.next())
            if(t.countTokens()==3&&t.nextToken().toLongOrNull()!=null&&t.nextToken().toLongOrNull()!=null&&t.nextToken().toLongOrNull()!=null)return true
        }
        return false
    }
    fun layerList(raw:String):Boolean=raw.isNotBlank()&&!errors.containsMatchIn(raw)&&
        !raw.startsWith("Usage:",true)&&!raw.startsWith("Unknown option",true)
    // A locked screen or task transition can legitimately have no resumed app.
    fun foreground(raw:String):Boolean=!errors.containsMatchIn(raw)&&
        (raw.contains("ACTIVITY MANAGER ACTIVITIES",true)||raw.lineSequence().any{
            val line=it.trimStart()
            line.startsWith("topResumedActivity")||line.startsWith("mResumedActivity")||line.startsWith("ResumedActivity")
        })
}
