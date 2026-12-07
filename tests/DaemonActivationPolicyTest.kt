package com.qtools.originos
import org.junit.Test
import org.junit.Assert.*
import java.io.ByteArrayInputStream

class DaemonActivationPolicyTest {
    @Test fun fixedLauncherAndNoSecretArguments(){
        val args=DaemonActivationPolicy.launchArgs("com.qtools.QToolsDaemonMain")
        assertEquals(listOf("/system/bin/nohup","/system/bin/setsid","/system/bin/app_process","/system/bin","--nice-name=qtools-daemon","com.qtools.QToolsDaemonMain","--key-stdin"),args)
        assertEquals(7,args.size)
    }
    @Test fun exactInputLengthAndNoTrailingData(){
        val key=ByteArray(32){it.toByte()}
        assertArrayEquals(key,DaemonActivationPolicy.readKey(ByteArrayInputStream(key)))
        val split=object:ByteArrayInputStream(key){override fun read(b:ByteArray,off:Int,len:Int)=super.read(b,off,minOf(3,len))}
        assertArrayEquals(key,DaemonActivationPolicy.readKey(split))
        for(n in listOf(0,1,31,33,64))assertTrue(runCatching{DaemonActivationPolicy.readKey(ByteArrayInputStream(ByteArray(n)))}.isFailure)
    }
}
