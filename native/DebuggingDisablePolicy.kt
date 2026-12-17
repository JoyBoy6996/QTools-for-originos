package com.qtools.originos

/** A disable-only allowlist. No arbitrary settings names, values, or commands. */
internal object DebuggingDisablePolicy {
    const val OP="debugging.disable"
    private const val DEVELOPER="development_settings_enabled"
    private const val WIRELESS="adb_wifi_enabled"
    data class Result(val key:String,val before:String?,val after:String?,val attempted:Boolean,
        val writeError:String?,val readError:String?)
    fun keys(target:String):List<String> = when(target){
        "developer"->listOf(DEVELOPER)
        "wireless"->listOf(WIRELESS)
        // Disable wireless before Developer Options, which may itself shut down adbd.
        "both"->listOf(WIRELESS,DEVELOPER)
        else->throw IllegalArgumentException("Unknown debugging option")
    }
    fun complete(target:String,developer:Boolean,wireless:Boolean):Boolean=when(target){
        "developer"->!developer
        "wireless"->!wireless
        "both"->!developer&&!wireless
        else->throw IllegalArgumentException("Unknown debugging option")
    }
    /** Match the user's tested shell invocation, without inheriting the app_process
     * classpath/activation environment. Only these four literal commands can be built.
     */
    fun command(key:String,write:Boolean):List<String>{
        require(key==DEVELOPER||key==WIRELESS)
        val line=if(write)"/system/bin/settings put global "+key+" 0" else "/system/bin/settings get global "+key
        return listOf("/system/bin/sh","-c","unset CLASSPATH QTOOLS_DAEMON_APK QTOOLS_DAEMON_TOKEN; "+line)
    }
    private fun safe(message:String?):String=message.orEmpty().replace(Regex("[\\p{Cntrl}\\s]+")," ").trim().take(180).ifBlank{"Settings command failed"}
    private fun value(raw:String):String{
        val text=raw.trim()
        check(text=="0"||text=="1"){"Unexpected settings readback: "+safe(text)}
        return text
    }
    private fun checkedWrite(raw:String){
        val text=raw.trim()
        // The settings CLI can report an exception on stdout/stderr even if its exit
        // status is zero. Do not silently treat such output as acknowledgement.
        check(text.isBlank()||text.equals("success",ignoreCase=true)){"Settings write response: "+safe(text)}
    }
    fun execute(target:String,run:(List<String>)->String):List<Result>{
        return keys(target).map{key->
            val before=runCatching{value(run(command(key,false)))}
            val attempted=before.getOrNull()!="0"
            val write=if(attempted)runCatching{checkedWrite(run(command(key,true)))} else null
            // Observe the actual value regardless of the CLI exit status. Never
            // automatically repeat a write after an uncertain acknowledgement.
            val after=runCatching{value(run(command(key,false)))}
            Result(key,before.getOrNull(),after.getOrNull(),attempted,
                write?.exceptionOrNull()?.let{safe(it.message)},
                (after.exceptionOrNull()?:before.exceptionOrNull())?.let{safe(it.message)})
        }
    }
}
