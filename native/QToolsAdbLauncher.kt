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
            val apk=System.getenv("QTOOLS_DAEMON_APK")?:error("Missing installed APK")
            WirelessAdbPolicy.command(apk,QToolsAdbLauncher::class.java.name,"--launch")
            check(File(apk).isFile&&File(apk).canRead())
            val runner=DumpRunner(3000,65536)
            try{
                check(runner.run(listOf("/system/bin/am","get-current-user")).trim()=="0"){"Owner profile required"}
                val pkg="com.qtools"+".originos"
                check(runner.run(listOf("/system/bin/pm","path","--user","0",pkg)).lineSequence()
                    .map{it.trim()}.any{it=="package:"+apk}){"Installed APK mismatch"}
            }finally{runner.close()}
            when(args.singleOrNull()){
                "--launch"->{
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
                "--recover"->println(DaemonRecovery.stopAll())
                "--cleanup"->{
                    val child=detached(apk,listOf("/system/bin/nohup","/system/bin/setsid","/system/bin/app_process","/system/bin","--nice-name=qtools-adb-cleanup",QToolsAdbLauncher::class.java.name,"--disable-debugging"))
                    child.outputStream.close()
                    println(WirelessAdbPolicy.CLEANUP_MARKER)
                }
                "--disable-debugging"->{
                    val settings=DumpRunner(3000,4096)
                    try{
                        settings.run(listOf("/system/bin/settings","put","global","development_settings_enabled","0"))
                        settings.run(listOf("/system/bin/settings","put","global","adb_wifi_enabled","0"))
                    }finally{settings.close()}
                }
                else->error("Unsupported activation mode")
            }
        }catch(_:Exception){System.err.println("QTools ADB helper failed");kotlin.system.exitProcess(1)}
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
