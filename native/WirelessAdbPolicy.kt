package com.qtools.originos

internal object WirelessAdbPolicy {
    const val PAIR_TIMEOUT_MS=300000L
    const val LOOPBACK="127.0.0.1"
    const val START_MARKER="QTOOLS_ADB_LAUNCHED"
    const val CLEANUP_MARKER="QTOOLS_ADB_CLEANUP_REQUESTED"
    fun validCode(code:String)=code.length==6&&code.all{it in '0'..'9'}
    fun validPort(port:Int)=port in 1..65535
    /** A discovered port alone is not authenticated. Never send the Domain key to it. */
    fun connectionPort(system:Int):Int{
        check(validPort(system)){"Automatic connection discovery could not verify Android's port. Reopen Wireless Debugging and retry."}
        return system
    }
    /** Only a six-digit code for the currently discovered local pairing endpoint. */
    fun reply(raw:String,discovered:Int):Pair<Int,String>{
        val code=raw.trim()
        require(validPort(discovered)){"Pairing service not discovered. Reopen the pairing code dialog."}
        require(validCode(code)){"Enter the six-digit pairing code"}
        return discovered to code
    }
    fun command(apk:String,entry:String,mode:String):String{
        require(apk.startsWith("/data/app/")&&apk.endsWith("/base.apk")&&apk.all{it.isLetterOrDigit()||it in "/._-+=~"}){"Unexpected installed APK path"}
        require(entry in setOf("com.qtools.QToolsAdbLauncher","com.qtools"+".originos.QToolsAdbLauncher"))
        require(mode in setOf("--launch","--recover","--cleanup"))
        return "exec:CLASSPATH='"+apk+"' QTOOLS_DAEMON_APK='"+apk+"' /system/bin/app_process /system/bin --nice-name=qtools-adb-activation "+entry+" "+mode
    }
}
