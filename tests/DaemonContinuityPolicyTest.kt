package com.qtools.originos

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File

class DaemonContinuityPolicyTest {
    private val old="/data/app/~~old/com.qtools.originos-old/base.apk"
    private val next="/data/app/~~new/com.qtools.originos-new/base.apk"
    private val signer="a".repeat(64)
    private val other="b".repeat(64)
    private fun rejected(block:()->Unit)=assertTrue(runCatching(block).isFailure)

    @Test fun targetIsInstalledDifferentAndSameOwnerAndSigner(){
        DaemonContinuityPolicy.requireTarget(next,next,old,10123,10123,signer,signer)
        rejected{DaemonContinuityPolicy.requireTarget(next,old,old,10123,10123,signer,signer)}
        rejected{DaemonContinuityPolicy.requireTarget(old,old,old,10123,10123,signer,signer)}
        rejected{DaemonContinuityPolicy.requireTarget(next,next,old,10123,10124,signer,signer)}
        rejected{DaemonContinuityPolicy.requireTarget(next,next,old,10123,10123,signer,other)}
        rejected{DaemonContinuityPolicy.requireTarget(next,next,old,2000,2000,signer,signer)}
        for(path in listOf("/sdcard/base.apk","/data/local/tmp/base.apk","/data/app/a/../base.apk",
            "/data/app//base.apk","/data/app/a/split.apk","/data/app/a\n/base.apk")){
            rejected{DaemonContinuityPolicy.requireTarget(path,path,old,10123,10123,signer,signer)}
        }
    }
    @Test fun exactSortedSignerSetOnly(){
        assertTrue(DaemonContinuityPolicy.validSigners(signer+","+other))
        for(v in listOf("",signer+","+signer,other+","+signer,"g".repeat(64),signer.uppercase())){
            assertFalse(DaemonContinuityPolicy.validSigners(v))
        }
    }
    @Test fun oneShotPipeAuthorizationAndCommitAreSeparate(){
        val key=ByteArray(32){it.toByte()};val digest=ByteArray(32){(31-it).toByte()}
        val raw=ByteArrayOutputStream()
        val out=DataOutputStream(raw)
        DaemonContinuityPolicy.write(out,DaemonContinuityPolicy.Authorization(key,10123,digest,signer))
        out.writeByte(DaemonContinuityPolicy.COMMIT)
        val input=DataInputStream(ByteArrayInputStream(raw.toByteArray()))
        val parsed=DaemonContinuityPolicy.read(input)
        assertArrayEquals(key,parsed.key);assertArrayEquals(digest,parsed.digest)
        assertEquals(10123,parsed.uid);assertEquals(signer,parsed.signers)
        assertEquals(DaemonContinuityPolicy.COMMIT,input.read());assertEquals(-1,input.read())
        parsed.erase()
        assertArrayEquals(ByteArray(32),parsed.key);assertArrayEquals(ByteArray(32),parsed.digest)
    }
    @Test fun truncatedAndCorruptedAuthorizationFailsClosed(){
        val raw=ByteArrayOutputStream()
        DaemonContinuityPolicy.write(DataOutputStream(raw),DaemonContinuityPolicy.Authorization(ByteArray(32),10123,ByteArray(32),signer))
        val bytes=raw.toByteArray()
        for(n in bytes.indices)rejected{DaemonContinuityPolicy.read(DataInputStream(ByteArrayInputStream(bytes.copyOf(n))))}
        val corrupt=bytes.clone();corrupt[0]=0
        rejected{DaemonContinuityPolicy.read(DataInputStream(ByteArrayInputStream(corrupt)))}
        rejected{DaemonContinuityPolicy.write(DataOutputStream(ByteArrayOutputStream()),DaemonContinuityPolicy.Authorization(ByteArray(31),10123,ByteArray(32),signer))}
    }
    @Test fun digestChangesWithApkContents(){
        val f=File.createTempFile("qtools-update",".apk")
        try{
            f.writeText("old");val a=DaemonContinuityPolicy.digest(f)
            f.writeText("new");val b=DaemonContinuityPolicy.digest(f)
            assertFalse(a.contentEquals(b))
            assertEquals(32,b.size)
            f.writeText("");rejected{DaemonContinuityPolicy.digest(f)}
        }finally{f.delete()}
    }
    @Test fun onlyFixedHandoverOperationAndLaunchMode(){
        assertTrue(DaemonContinuityPolicy.OP in DaemonWire.operations)
        assertFalse("exec" in DaemonWire.operations)
        assertFalse("shell" in DaemonWire.operations)
        val argv=DaemonActivationPolicy.launchArgs("com.qtools.QToolsDaemonMain").dropLast(1)+DaemonContinuityPolicy.MODE
        assertEquals(listOf("/system/bin/nohup","/system/bin/setsid","/system/bin/app_process","/system/bin","--nice-name=qtools-daemon","com.qtools.QToolsDaemonMain",DaemonContinuityPolicy.MODE),argv)
    }
}
