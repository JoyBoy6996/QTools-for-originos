package com.qtools.originos

import java.io.InputStream

/** Fixed launcher only; no caller-supplied command, path or environment. */
internal object DaemonActivationPolicy {
    const val KEY_BYTES=32
    const val PROCESS_NAME="qtools-daemon"
    const val START_TIMEOUT_MS=18000L
    const val START_RETRY_MS=350L
    fun launchArgs(entryPoint:String):List<String> = listOf(
        "/system/bin/nohup","/system/bin/setsid","/system/bin/app_process",
        "/system/bin","--nice-name="+PROCESS_NAME,entryPoint,"--key-stdin")
    fun readKey(input:InputStream):ByteArray {
        val key=ByteArray(KEY_BYTES)
        try {
            var pos=0
            while(pos<key.size){
                val n=input.read(key,pos,key.size-pos)
                check(n>0){"Incomplete activation credential"}
                pos+=n
            }
            check(input.read()==-1){"Unexpected activation input"}
            return key
        }catch(e:Exception){key.fill(0);throw e}
    }
}
