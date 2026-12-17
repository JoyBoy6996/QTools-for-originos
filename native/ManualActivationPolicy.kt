package com.qtools.originos

import java.io.InputStream
import java.util.Base64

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
    // Fixed public errors only; never expose a provider exception, token or envelope.
    private val failures=mapOf(
        "ticket_invalid" to "Activation command expired, was cancelled or already used. Copy a fresh command.",
        "busy" to "Another privilege operation is active. Wait and copy a fresh command.",
        "monitoring" to "Stop FPS monitoring before activating Domain.",
        "update_pending" to "Domain is updating. Open QTools and wait for it to finish.",
        "key_failed" to "QTools could not prepare the Domain credential. Open QTools and check Access.",
        "receipt_invalid" to "Activation authorization expired. Check Domain status before retrying.",
        "verify_failed" to "Domain did not authenticate. Open QTools and check status or use Recovery.",
        "internal_error" to "QTools could not authorize this request. Open Access and copy a fresh command.",
        "shell_required" to "Run this command as ADB shell UID 2000, not root or a normal app.",
        "apk_invalid" to "QTools APK could not be verified. Open QTools and copy a fresh command.",
        "input_invalid" to "Activation command input is incomplete. Copy the entire command again.",
        "provider_failed" to "Could not contact QTools command authorization. Open QTools and copy a fresh command.",
        "envelope_invalid" to "Activation response could not be authenticated. Copy a fresh command.",
        "launch_failed" to "Domain process could not start. Check Access or use Recovery.",
        "completion_unknown" to "Domain activation could not be confirmed. Check Access before retrying."
    )
    class Failure(val code:String):IllegalStateException(ManualActivationPolicy.failures[code]?:ManualActivationPolicy.failures.getValue("internal_error"))
    fun failure(code:String):Nothing=throw Failure(code)
    fun isFailure(code:String)=code in failures
    fun <T> stage(code:String,work:()->T):T=try{work()}catch(e:Failure){throw e}catch(_:Exception){failure(code)}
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
            "[ -n \"\$APK\" ] || { echo QTools APK not found. >&2; exit 1; }; printf \"%s\\n\" \""+DaemonWire.hex(token)+"\" | "+
            "CLASSPATH=\"\$APK\" QTOOLS_DAEMON_APK=\"\$APK\" /system/bin/app_process /system/bin --nice-name=qtools-adb-activation "+entry+" "+MODE
        if(mode=="android")return shell
        // A single double-quoted remote command works in PowerShell, cmd.exe, and
        // POSIX terminals without the host expanding Android's dollar signs or quotes.
        // Encoding is solely for quoting. The short-lived ticket is not a permanent key.
        val encoded=Base64.getEncoder().encodeToString(shell.toByteArray(Charsets.UTF_8))
        return "adb shell -T \"echo "+encoded+" | /system/bin/toybox base64 -d | /system/bin/sh\""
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
        val suffix="}]"
        val results=output.lineSequence().map{it.trim()}.filter{it.startsWith("Result: Bundle[")}.toList()
        val result=results.singleOrNull()?:error("Invalid command activation response")
        val prefix="Result: Bundle[{"+field+"="
        if(result.startsWith(prefix)&&result.endsWith(suffix)){
            val value=result.removePrefix(prefix).removeSuffix(suffix)
            if(expected.matches(value))return value
        }
        val errorPrefix="Result: Bundle[{status="
        if(result.startsWith(errorPrefix)&&result.endsWith(suffix)){
            val code=result.removePrefix(errorPrefix).removeSuffix(suffix)
            if(isFailure(code))failure(code)
        }
        error("Invalid command activation response")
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
