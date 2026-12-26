package com.qtools.originos
internal object CompilerPolicy {
    val modes=setOf("speed-profile","speed","verify","reset")
    private val uuid=Regex("[0-9a-fA-F]{8}(?:-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}")
    fun validId(id:String)=uuid.matches(id)
    fun jobId(line:String):String?=Regex("Job running\\. To cancel it, run 'pm art cancel ("+uuid.pattern+")' in a separate shell\\.").matchEntire(line.trim())?.groupValues?.get(1)
    fun finalStatus(line:String):String?=Regex("Final Status:\\s*(PERFORMED|SKIPPED|CANCELLED|FAILED)").matchEntire(line.trim())?.groupValues?.get(1)
    fun statuses(raw:String):List<Pair<String,String>> = raw.lineSequence().mapNotNull{
        Regex("^\\s*([a-zA-Z0-9_-]+):\\s*\\[status=([a-zA-Z0-9_-]+)]\\s*\\[reason=[^\\]\\r\\n]+]\\s*\\[primary-abi].*$").matchEntire(it)?.let{m->m.groupValues[1] to m.groupValues[2]}
    }.distinct().toList()
    fun capabilities(help:String)=listOf("speed-profile","speed","verify","PRIORITY_BACKGROUND","--primary-dex","--reset","cancel","dump").all{help.contains(it)}
    fun battery(raw:String):Pair<Int,Int>?{
        fun field(key:String):Int?=raw.lineSequence().mapNotNull{Regex("^\\s*"+key+":\\s*(-?\\d+)\\s*$").matchEntire(it)?.groupValues?.get(1)?.toIntOrNull()}.toList().singleOrNull()
        val level=field("level")?:return null
        val scale=field("scale")?:return null
        val temp=field("temperature")?:return null
        if(scale<=0||level !in 0..scale||temp !in -200..1000)return null
        return (level.toLong()*100/scale).toInt() to temp
    }
    fun safety(battery:Pair<Int,Int>?,available:Long?):String?=when{
        battery==null->"Battery readings unavailable"
        battery.first<30->"Battery below 30%"
        battery.second>=400->"Battery temperature is 40 C or higher"
        available==null||available<1073741824L->"At least 1.07 GB free storage required"
        else->null
    }
    fun args(pkg:String,mode:String):List<String>{
        require(pkg.length in 1..300&&Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+$").matches(pkg)&&mode in modes)
        return if(mode=="reset")listOf("/system/bin/pm","compile","--reset",pkg)
        else listOf("/system/bin/pm","compile","-m",mode,"-p","PRIORITY_BACKGROUND","--primary-dex","-v",pkg)
    }
}
