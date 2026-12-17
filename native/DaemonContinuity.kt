package com.qtools.originos

import android.os.Process
import com.android.apksig.ApkVerifier
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileDescriptor
import java.io.FileInputStream
import java.security.MessageDigest
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit

/** A live, authenticated Domain may replace itself with the installed, same-signer APK.
 *  No retained executable, background watcher, ADB connection, or general launch API.
 */
internal object DaemonContinuity {
    private const val PACKAGE="com.qtools"+".originos"
    data class Installed(val apk:String,val uid:Int)
    fun installed():Installed {
        check(Process.myUid()==2000){"Shell UID required"}
        val runner=DumpRunner(3000,65536)
        try{
            check(runner.run(listOf("/system/bin/am","get-current-user")).trim()=="0"){"Owner profile required"}
            val paths=runner.run(listOf("/system/bin/pm","path","--user","0",PACKAGE)).lineSequence()
                .map{it.trim()}.filter{it.startsWith("package:")&&it.endsWith("/base.apk")}
                .map{it.removePrefix("package:")}.toList()
            val apk=paths.single()
            val file=File(apk)
            check(DaemonContinuityPolicy.validPath(apk)&&file.canonicalPath==apk&&file.isFile&&file.canRead()){"Invalid installed base APK"}
            val rows=runner.run(listOf("/system/bin/pm","list","packages","-U","--user","0",PACKAGE)).lineSequence()
                .map{it.trim()}.filter{it.startsWith("package:"+PACKAGE+" uid:")}.toList()
            val uid=rows.single().substringAfter(" uid:").trim().toInt()
            check(DaemonContinuityPolicy.validUid(uid)){"Unexpected application UID"}
            return Installed(apk,uid)
        }finally{runner.close()}
    }
    fun signers(apk:String):String {
        val result=ApkVerifier.Builder(File(apk)).setMinCheckedPlatformVersion(26).build().verify()
        check(result.isVerified&&result.signerCertificates.isNotEmpty()){"Installed APK signature verification failed"}
        val sha=MessageDigest.getInstance("SHA-256")
        val signers=result.signerCertificates.map{DaemonWire.hex(sha.digest(it.encoded))}.distinct().sorted().joinToString(",")
        check(DaemonContinuityPolicy.validSigners(signers)){"Unsupported signing certificate set"}
        return signers
    }
    fun prepare(key:ByteArray,owner:Int,oldApk:String,pinnedSigners:String,requested:String):Candidate {
        val target=installed()
        check(requested==target.apk&&requested!=oldApk&&owner==target.uid){"Installed update identity mismatch"}
        val signing=signers(target.apk)
        DaemonContinuityPolicy.requireTarget(requested,target.apk,oldApk,owner,target.uid,pinnedSigners,signing)
        val digest=DaemonContinuityPolicy.digest(File(target.apk))
        check(installed()==target){"Package changed during handover"}
        val argv=DaemonActivationPolicy.launchArgs(QToolsDaemonMain::class.java.name).dropLast(1)+DaemonContinuityPolicy.MODE
        val builder=ProcessBuilder(argv).directory(File("/data/local/tmp")).redirectError(File("/dev/null"))
        builder.environment().remove("QTOOLS_DAEMON_TOKEN")
        builder.environment()["CLASSPATH"]=target.apk
        builder.environment()["QTOOLS_DAEMON_APK"]=target.apk
        val child=builder.start()
        val candidate=Candidate(child)
        try{
            DaemonContinuityPolicy.write(candidate.input,DaemonContinuityPolicy.Authorization(key,owner,digest,signing))
            val ready=FutureTask<Int>{child.inputStream.read()}
            Thread(ready,"qtools-domain-handover-ready").apply{isDaemon=true;start()}
            try{check(ready.get(DaemonContinuityPolicy.PREPARE_MS,TimeUnit.MILLISECONDS)==DaemonContinuityPolicy.READY&&child.isAlive){"Updated Domain did not validate"}}
            finally{ready.cancel(true)}
            check(installed()==target){"Package changed before handover"}
            return candidate
        }catch(e:Exception){candidate.close();throw e}
        finally{digest.fill(0)}
    }
    class Candidate(private val child:java.lang.Process):AutoCloseable {
        val input=DataOutputStream(child.outputStream)
        // Only after the previous listener is closed and tools are disposed.
        fun commit(){
            try{
                check(child.isAlive){"Updated Domain exited before handover"}
                input.writeByte(DaemonContinuityPolicy.COMMIT);input.flush();input.close()
                child.inputStream.close()
            }catch(e:Exception){close();throw e}
        }
        override fun close(){
            runCatching{input.close()}
            if(child.isAlive)runCatching{child.destroyForcibly()}
            runCatching{child.inputStream.close()}
        }
    }
    /** Child validates everything independently, then blocks on a single commit byte.
     *  EOF or timeout before commit means the parent did not relinquish ownership.
     */
    fun receive(apk:String):DaemonContinuityPolicy.Authorization {
        val input=DataInputStream(FileInputStream(FileDescriptor.`in`))
        val auth=DaemonContinuityPolicy.read(input)
        try{
            val target=installed()
            check(target.apk==apk&&target.uid==auth.uid){"Updated installed package mismatch"}
            check(signers(apk)==auth.signers){"Updated signing certificate mismatch"}
            check(DaemonWire.equal(DaemonContinuityPolicy.digest(File(apk)),auth.digest)){"Updated APK digest mismatch"}
            check(installed()==target){"Package changed during handover"}
            System.out.write(DaemonContinuityPolicy.READY);System.out.flush()
            val commit=FutureTask<Int>{input.read()}
            Thread(commit,"qtools-domain-handover-commit").apply{isDaemon=true;start()}
            try{check(commit.get(DaemonContinuityPolicy.COMMIT_MS,TimeUnit.MILLISECONDS)==DaemonContinuityPolicy.COMMIT){"Handover was not committed"}}
            finally{commit.cancel(true)}
            check(installed()==target){"Package changed before starting updated Domain"}
            return auth
        }catch(e:Exception){auth.erase();throw e}
        finally{input.close()}
    }
}
