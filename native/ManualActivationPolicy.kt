package com.qtools.originos

import java.io.InputStream

/** Small fixed protocol for user-copied activation commands. No permanent key in copied text. */
internal object ManualActivationPolicy {
    const val MODE="--manual-activate-stdin"
    const val TICKET_MS=180000L
    const val CLAIM_MS=45000L
    const val PAYLOAD_BYTES=65
    const val ENVELOPE_BYTES=32+PAYLOAD_BYTES+16
    const val PACKAGE="com.qtools"+".originos"
    const val AUTHORITY=PACKAGE+".command-activation"
    private val label="QTools manual activation v1".toByteArray(Charsets.US_ASCII)
    fun validMode(mode:String)=mode=="computer"||mode=="android"
    fun hex(raw:String,bytes:Int):ByteArray{
        require(raw.length==bytes*2&&raw.all{it in "0123456789abcdef"}){"Invalid command authorization"}
        return ByteArray(bytes){raw.substring(it*2,it*2+2).toInt(16).toByte()}
    }
    fun proof(token:ByteArray,nonce:ByteArray):ByteArray{
        require(token.size==32&&nonce.size==32)
        return DaemonWire.tag(token,"request",label,nonce)
    }
    fun command(mode:String,token:ByteArray,entry:String):String {
        require(validMode(mode)&&token.size==32)
        require(entry in setOf("com.qtools.QToolsAdbLauncher",PACKAGE+".QToolsAdbLauncher"))
        val shell="APK=\$(pm path --user 0 $PACKAGE | grep \"/base[.]apk\$\" | cut -c9-); "+
            "[ -n \"\$APK\" ] && printf \"%s\\n\" \""+DaemonWire.hex(token)+"\" | "+
            "CLASSPATH=\"\$APK\" QTOOLS_DAEMON_APK=\"\$APK\" /system/bin/app_process /system/bin --nice-name=qtools-adb-activation "+entry+" "+MODE
        return if(mode=="computer")"adb shell -T '"+shell+"'" else shell
    }
    fun readToken(input:InputStream):ByteArray{
        val raw=ByteArray(65)
        try{
            var pos=0
            while(pos<raw.size){
                val n=input.read(raw,pos,raw.size-pos)
                require(n>0){"Incomplete activation command"}
                pos+=n
            }
            require(raw[64]==10.toByte()&&input.read()==-1){"Invalid activation command"}
            return hex(String(raw,0,64,Charsets.US_ASCII),32)
        }finally{raw.fill(0)}
    }
    /** Read exactly one expected field from the private content-command pipe.
     * Do not surface unexpected command output, which may contain authorization material.
     */
    fun response(output:String,field:String,expected:Regex):String{
        require(field=="payload"||field=="status")
        val prefix="Result: Bundle[{"+field+"="
        val suffix="}]"
        val values=output.lineSequence().map{it.trim()}.filter{it.startsWith(prefix)&&it.endsWith(suffix)}
            .map{it.removePrefix(prefix).removeSuffix(suffix)}.toList()
        val value=values.singleOrNull()?:error("Command activation was not authorized")
        check(expected.matches(value)){"Invalid command activation response"}
        return value
    }
    internal class Ticket(private val token:ByteArray,val deadline:Long){
        private var used=false
        @Synchronized fun take(now:Long,nonce:ByteArray,proof:ByteArray):ByteArray{
            check(!used&&now<deadline){"Command expired or already used"}
            check(DaemonWire.equal(ManualActivationPolicy.proof(token,nonce),proof)){"Invalid command authorization"}
            used=true
            return token.copyOf().also{token.fill(0)}
        }
        @Synchronized fun erase(){used=true;token.fill(0)}
    }
}
