package com.qtools.originos

internal object WirelessAdbPolicy {
    const val PAIR_TIMEOUT_MS=300000L
    const val LOOPBACK="127.0.0.1"
    const val START_MARKER="QTOOLS_ADB_LAUNCHED"
    const val CLEANUP_MARKER="QTOOLS_ADB_CLEANUP_REQUESTED"
    fun validCode(code:String)=code.length==6&&code.all{it in '0'..'9'}
    fun validPort(port:Int)=port in 1..65535
    fun connectionPort(system:Int,manual:Int,discovered:Int):Int{
        if(validPort(system)){
            require(manual==0||manual==system){"Connection port does not match Android Wireless Debugging"}
            return system
        }
        if(validPort(manual))return manual
        val hint=if(validPort(discovered))" (discovery suggests "+discovered+")" else ""
        error("Android did not expose the verified connection port"+hint+". Confirm the port shown under Wireless Debugging in Android Settings, then enter it in Manual connection port.")
    }
    /** Manual fallback accepts the local pairing port plus the code, never a hostname. */
    fun reply(raw:String,discovered:Int):Pair<Int,String>{
        val parts=raw.trim().split(Regex("\\s+"))
        if(parts.size==1&&validPort(discovered)&&validCode(parts[0]))return discovered to parts[0]
        require(parts.size==2&&validCode(parts[1])){"Enter the six-digit pairing code, or pairing port followed by code"}
        val port=parts[0].toIntOrNull()?:0
        require(validPort(port)){"Invalid local pairing port"}
        require(!validPort(discovered)||port==discovered){"Pairing port does not match the discovered dialog"}
        return port to parts[1]
    }
    fun command(apk:String,entry:String,mode:String):String{
        require(apk.startsWith("/data/app/")&&apk.endsWith("/base.apk")&&apk.all{it.isLetterOrDigit()||it in "/._-+=~"}){"Unexpected installed APK path"}
        require(entry in setOf("com.qtools.QToolsAdbLauncher","com.qtools"+".originos.QToolsAdbLauncher"))
        require(mode in setOf("--launch","--recover","--cleanup"))
        return "exec:CLASSPATH='"+apk+"' QTOOLS_DAEMON_APK='"+apk+"' /system/bin/app_process /system/bin --nice-name=qtools-adb-activation "+entry+" "+mode
    }
}
