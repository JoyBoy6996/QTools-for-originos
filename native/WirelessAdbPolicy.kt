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
    private val receiptLine=Regex("""Result: Bundle\[\{status=([0-9a-f]{64})}\]""")
    /** Send only the public, one-use challenge to the fixed shell-only provider.
     * The persistent Domain key is never part of this command. */
    fun witnessCommand(packageName:String,challenge:ByteArray):String{
        require(packageName=="com.qtools"+".originos"&&challenge.size==32){"Invalid wireless witness target"}
        return "exec:/system/bin/content call --user 0 --uri content://"+packageName+
            ".wireless-witness --method verifyWireless --arg "+DaemonWire.hex(challenge)
    }
    /** Android may print diagnostic lines before or after the result. Require one
     * unambiguous structured receipt, not just the first line or any hex token. */
    fun witnessReceipt(output:String):String{
        require(output.length<MAX_RESPONSE_BYTES){"Wireless verification response too large"}
        val results=output.lineSequence().map{it.trim()}.filter{it.startsWith("Result:")}.toList()
        val line=results.singleOrNull()?.let{receiptLine.matchEntire(it)}
            ?:error("Android did not return a valid wireless verification receipt. Retry activation.")
        return line.groupValues[1]
    }
    fun uniqueResponse(output:String,accept:(String)->Boolean):String{
        require(output.length<MAX_RESPONSE_BYTES){"ADB response too large"}
        return output.lineSequence().map{it.trim()}.filter(accept).singleOrNull()
            ?:error("ADB helper did not return a unique response. Retry or recover Domain.")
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
        require(mode in setOf("--launch","--recover"))
        return "exec:CLASSPATH='"+apk+"' QTOOLS_DAEMON_APK='"+apk+"' /system/bin/app_process /system/bin --nice-name=qtools-adb-activation "+entry+" "+mode
    }
}
