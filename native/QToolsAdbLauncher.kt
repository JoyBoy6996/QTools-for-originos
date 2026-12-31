package com.qtools.originos

import android.os.Process
import java.io.File
import java.io.DataInputStream
import java.io.FileInputStream
import java.io.FileDescriptor
import java.util.concurrent.TimeUnit

/** Fixed local ADB entry point. No arbitrary commands, paths from JS, or key in argv/env. */
object QToolsAdbLauncher {
    @JvmStatic fun main(args:Array<String>){
        try{
            check(Process.myUid()==2000){"Shell UID required"}
            val apk=run{
                val path=checkNotNull(System.getenv("QTOOLS_DAEMON_APK"))
                WirelessAdbPolicy.command(path,QToolsAdbLauncher::class.java.name,"--launch")
                check(File(path).isFile&&File(path).canRead())
                DumpRunner(5000,65536).use{runner->
                    check(runner.run(listOf("/system/bin/am","get-current-user")).trim()=="0")
                    val pkg="com.qtools"+".originos"
                    check(runner.run(listOf("/system/bin/pm","path","--user","0",pkg)).lineSequence()
                        .map{it.trim()}.any{it=="package:"+path})
                }
                path
            }
            when(args.singleOrNull()){
                "--launch"->{
                    DaemonRecovery.requireAbsent()
                    val key=ByteArray(DaemonActivationPolicy.KEY_BYTES)
                    try{
                        // Raw ADB exec stream does not need a half-close: exactly 32 bytes are read here;
                        // the actual daemon receives those bytes via its existing EOF-checked stdin contract.
                        DataInputStream(FileInputStream(FileDescriptor.`in`)).readFully(key)
                        val child=detached(apk,DaemonActivationPolicy.launchArgs(QToolsDaemonMain::class.java.name))
                        try{child.outputStream.use{it.write(key);it.flush()};if(child.waitFor(200,TimeUnit.MILLISECONDS))check(child.exitValue()==0)}
                        catch(e:Exception){try{child.destroyForcibly()}catch(_:Exception){};throw e}
                        println(WirelessAdbPolicy.START_MARKER)
                    }finally{key.fill(0)}
                }
                "--verify"->{
                    val nonce=ByteArray(32)
                    try{
                        DataInputStream(FileInputStream(FileDescriptor.`in`)).readFully(nonce)
                        val result=witnessCall(DaemonWire.hex(nonce))
                        println(result)
                    }finally{nonce.fill(0)}
                }
                "--recover"->println(DaemonRecovery.stopAll())
                else->error("Unsupported activation mode")
            }
        }catch(e:Exception){
            System.err.println("QTools ADB helper failed")
            kotlin.system.exitProcess(1)
        }
    }
    private fun witnessCall(arg:String):String{
        val runner=DumpRunner(7000,4096)
        try{
            val output=runner.run(listOf("/system/bin/content","call","--user","0","--uri",
                "content://com.qtools"+".originos.wireless-witness","--method","verifyWireless","--arg",arg))
            val result=output.lineSequence().map{it.trim()}.filter{it.startsWith("Result: Bundle[")}.single()
            val match=Regex("Result: Bundle\\[\\{status=([0-9a-f]{64})}\\]").matchEntire(result)
            return checkNotNull(match){"Invalid wireless witness response"}.groupValues[1]
        }finally{runner.close()}
    }
    private fun detached(apk:String,command:List<String>):java.lang.Process{
        val builder=ProcessBuilder(command).directory(File("/data/local/tmp"))
            .redirectOutput(File("/dev/null")).redirectError(File("/dev/null"))
        builder.environment().remove("QTOOLS_DAEMON_TOKEN")
        builder.environment()["CLASSPATH"]=apk
        builder.environment()["QTOOLS_DAEMON_APK"]=apk
        return builder.start()
    }
}
