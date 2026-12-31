package com.qtools.originos

internal object WirelessAdbPolicy {
    private fun witnessHex(raw:String):ByteArray{
        require(raw.length==64&&raw.all{it in "0123456789abcdef"}){"Invalid wireless witness"}
        return ByteArray(32){raw.substring(it*2,it*2+2).toInt(16).toByte()}
    }
    const val PAIR_TIMEOUT_MS=300000L
    const val LOOPBACK="127.0.0.1"
    const val START_MARKER="QTOOLS_ADB_LAUNCHED"
    const val MAX_RESPONSE_BYTES=8192
    fun isReceipt(raw:String)=raw.length==64&&raw.all{it in "0123456789abcdef"}
    // Same structured content-call response as the original wireless launcher.
    fun witnessReceipt(output:String):String{
        val results=output.lineSequence().map{it.trim()}.filter{it.startsWith("Result: Bundle[")}.toList()
        val result=results.singleOrNull()?:error("Invalid wireless verification response")
        val prefix="Result: Bundle[{status="
        val suffix="}]"
        check(result.startsWith(prefix)&&result.endsWith(suffix)){"Invalid wireless verification response"}
        val value=result.removePrefix(prefix).removeSuffix(suffix)
        check(isReceipt(value)){"Invalid wireless verification response"}
        return value
    }
    /** Legacy ADB exec replies are newline-terminated, not EOF-terminated.
     * Ignore diagnostic lines before a known marker, never wait for EOF after it. */
    fun readReply(input:java.io.InputStream,accept:(String)->Boolean,checkDeadline:()->Unit):String{
        val line=java.io.ByteArrayOutputStream()
        var total=0
        while(total<MAX_RESPONSE_BYTES){
            checkDeadline()
            val b=input.read()
            if(b<0||b==10){
                val value=line.toString("UTF-8").trim()
                check(value!="QTools ADB helper failed"){"ADB helper failed. Retry or recover Domain."}
                if(accept(value))return value
                if(b<0)break
                line.reset()
            }else line.write(b)
            total++
        }
        error("ADB helper did not return the expected response. Retry or recover Domain.")
    }
    fun validCode(code:String)=code.length==6&&code.all{it in '0'..'9'}
    fun validPort(port:Int)=port in 1..65535
    /** Prefer Android's own port. mDNS supplies only a candidate, never authentication. */
    fun connectionPort(system:Int,discovered:Int=0):Int{
        if(validPort(system))return system
        check(validPort(discovered)){"Wireless ADB connection service not discovered. Check that Wireless Debugging is enabled and retry."}
        return discovered
    }
    /** One-use challenge for a local shell Binder round trip, not a Domain credential. */
    internal class Witness(private val deadline:Long){
        private val challenge=DaemonWire.random()
        private val receipt=DaemonWire.random()
        private var answered=false
        private var closed=false
        @Synchronized fun nonce():ByteArray{
            check(!closed)
            return challenge.copyOf()
        }
        @Synchronized fun answer(raw:String,now:Long):String{
            check(!closed&&!answered&&now<deadline){"Wireless ADB verification expired or already used"}
            val supplied=witnessHex(raw)
            try{check(DaemonWire.equal(challenge,supplied)){"Wireless ADB challenge mismatch"}}
            finally{supplied.fill(0)}
            answered=true
            return DaemonWire.hex(receipt)
        }
        @Synchronized fun verify(raw:String,now:Long){
            try{
                check(!closed&&answered&&now<deadline){"Wireless ADB shell was not verified"}
                val supplied=witnessHex(raw)
                try{check(DaemonWire.equal(receipt,supplied)){"Wireless ADB shell receipt mismatch"}}
                finally{supplied.fill(0)}
            }finally{erase()}
        }
        @Synchronized fun erase(){closed=true;challenge.fill(0);receipt.fill(0)}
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
        require(mode in setOf("--launch","--recover","--verify"))
        return "exec:CLASSPATH='"+apk+"' QTOOLS_DAEMON_APK='"+apk+"' /system/bin/app_process /system/bin --nice-name=qtools-adb-activation "+entry+" "+mode
    }
}
