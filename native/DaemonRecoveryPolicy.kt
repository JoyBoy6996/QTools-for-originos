package com.qtools.originos

/** Exact legacy/new QTools name, shell UID and app_process identity only. */
internal object DaemonRecoveryPolicy {
    private const val name="qtools-daemon"
    private val launchers=setOf("app_process","app_process32","app_process64")
    private val entries=setOf("com.qtools.QToolsDaemonMain","com.qtools"+".originos.QToolsDaemonMain")
    data class Identity(val pid:Int,val started:Long)
    data class Stat(val state:Char,val started:Long)
    fun candidate(processName:String,args:List<String>):Boolean =
        processName==name||args.firstOrNull()==name||
            (args.firstOrNull()?.substringAfterLast('/') in launchers&&
                "--nice-name="+name in args&&args.any{it in entries})
    fun commandMatches(args:List<String>):Boolean =
        args.firstOrNull()==name||(args.firstOrNull()?.substringAfterLast('/') in launchers&&
            "--nice-name="+name in args&&args.any{it in entries})
    fun executableMatches(path:String)=path.substringAfterLast('/') in launchers
    fun shellUid(value:String):Boolean=value=="2000"||value=="shell"
    fun parseStat(raw:String):Stat{
        val end=raw.lastIndexOf(')')
        require(end>=0)
        val tail=raw.substring(end+1).trim().split(Regex("\\s+"))
        require(tail.size>=20&&tail[0].length==1)
        return Stat(tail[0].single(),tail[19].toLong().also{require(it>=0)})
    }
    fun parseUid(raw:String):Boolean{
        val line=raw.lineSequence().firstOrNull{it.startsWith("Uid:")}?:error("Missing process UID")
        val ids=line.substringAfter(':').trim().split(Regex("\\s+"))
        return ids.size==4&&ids.all{it=="2000"}
    }
    fun candidates(ps:String,self:Int):List<Int>{
        val lines=ps.lineSequence().filter{it.isNotBlank()}.toList()
        check(lines.isNotEmpty()&&lines.first().trim().split(Regex("\\s+"))==listOf("PID","UID","NAME","ARGS")){"Unexpected process-list format"}
        val out=linkedSetOf<Int>()
        for(line in lines.drop(1)){
            val fields=line.trim().split(Regex("\\s+"),limit=4)
            check(fields.size>=3){"Incomplete process-list row"}
            val pid=fields[0].toIntOrNull()?:error("Invalid process-list PID")
            if(pid<=1||pid==self||!shellUid(fields[1]))continue
            val args=fields.getOrElse(3){""}.trim().split(Regex("\\s+")).filter{it.isNotEmpty()}
            if(candidate(fields[2],args))out.add(pid)
        }
        check(out.size<=64){"Unexpected number of QTools daemon candidates"}
        return out.toList()
    }
}
