package com.qtools.originos

internal object DiagnosticsPolicy {
    val tools=setOf("FPS","Hardware","CoreSync","SystemTweaks","AppManager","AppCompiler","Shell","NetworkLock","RefreshRate","GameMode","FrameEngine","MonsterMode","RamMonitor","BatteryMonitor","ApkEditor","FileManager","PrivilegeProvider","none")
    val crashKinds=setOf("null_pointer","illegal_state","illegal_argument","security","out_of_memory","javascript","other")
    fun valid(tool:String,event:String,outcome:String):Boolean = tool in tools && when(event){
        "open" -> tool!="none" && outcome=="opened"
        "operation" -> tool!="none" && outcome in setOf("success","failure","unverified","cancelled")
        "activation" -> tool=="PrivilegeProvider" && outcome in setOf("success","failure")
        "provider" -> tool=="PrivilegeProvider" && outcome in setOf("domain","shizuku")
        "crash" -> outcome in crashKinds
        else -> false
    }
    fun model(manufacturer:String,model:String):String {
        val maker=manufacturer.lowercase(java.util.Locale.ROOT)
        val code=model.uppercase(java.util.Locale.ROOT)
        return if(maker in setOf("vivo","iqoo")&&Regex("^[IV][0-9]{4}[A-Z]{0,3}$").matches(code)) code else if(maker in setOf("vivo","iqoo")) "vivo-other" else "other"
    }
    fun originMajor(value:String):Int = Regex("^(?:OriginOS\\s*)?(\\d{1,2})(?:\\.\\d+){0,3}$",RegexOption.IGNORE_CASE).matchEntire(value.trim())?.groupValues?.get(1)?.toIntOrNull()?.takeIf{it in 1..30}?:0
    fun version(value:String):String = value.trim().takeIf{Regex("^[0-9]+(?:\\.[0-9]+){1,3}(?:[- ][a-zA-Z0-9.]{1,20})?$").matches(it)&&it.length<=40}?.lowercase(java.util.Locale.ROOT)?:"unknown"
    fun crash(t:Throwable):String=when(t){
        is OutOfMemoryError->"out_of_memory"
        is NullPointerException->"null_pointer"
        is IllegalStateException->"illegal_state"
        is IllegalArgumentException->"illegal_argument"
        is SecurityException->"security"
        else->if(t.javaClass.name.startsWith("com.facebook.react.")&&t.javaClass.simpleName.contains("Javascript",true))"javascript" else "other"
    }
}
