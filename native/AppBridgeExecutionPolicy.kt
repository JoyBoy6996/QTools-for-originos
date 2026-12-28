package com.qtools.originos

/** Bounded process request parsing. Shell commands are executed only after explicit session consent. */
internal object AppBridgeExecutionPolicy {
    data class Request(val argv:List<String>,val environment:Map<String,String>,val directory:String)
    private val envName=Regex("[A-Za-z_][A-Za-z0-9_]{0,127}")
    private val baseEnv=mapOf("PATH" to "/system/bin:/system/xbin:/vendor/bin","HOME" to "/data/local/tmp","TMPDIR" to "/data/local/tmp",
        "USER" to "shell","LOGNAME" to "shell","ANDROID_ROOT" to "/system","ANDROID_DATA" to "/data")
    fun parse(command:List<String>,env:List<String>?,directory:String?):Request {
        require(command.size in 1..128&&command.first().isNotBlank()&&command.all{it.length<=16384&&'\u0000' !in it}&&command.sumOf{it.length}<=32768){"Invalid process arguments"}
        val dir=directory?.takeIf{it.isNotEmpty()}?:"/data/local/tmp"
        require(dir.startsWith("/")&&dir.length<=4096&&'\u0000' !in dir){"Invalid process directory"}
        val values=baseEnv.toMutableMap()
        require((env?.size?:0)<=128&&((env?.sumOf{it.length})?:0)<=32768){"Invalid process environment"}
        env?.forEach{entry->
            val pos=entry.indexOf('=')
            require(pos>0&&'\u0000' !in entry){"Malformed environment entry"}
            val key=entry.substring(0,pos)
            require(envName.matches(key)&&!key.startsWith("QTOOLS_")){"Invalid environment key"}
            values[key]=entry.substring(pos+1)
        }
        // No inherited worker environment, Domain secret or APK classpath.
        return Request(command.toList(),values.toMap(),dir)
    }
}
