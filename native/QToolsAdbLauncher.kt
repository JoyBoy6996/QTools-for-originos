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
                "--verify"->{
                    val nonce=ByteArray(32)
                    try{
                        DataInputStream(FileInputStream(FileDescriptor.`in`)).readFully(nonce)
                        val result=manualCall("verifyWireless",DaemonWire.hex(nonce),7000)
                        println(ManualActivationPolicy.response(result,"status",Regex("[0-9a-f]{64}")))
                    }finally{nonce.fill(0)}
                }
                ManualActivationPolicy.MODE->manualActivate(apk)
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
        }catch(_:Exception){
            System.err.println(if(args.singleOrNull()==ManualActivationPolicy.MODE)
                "Command activation did not confirm. Open QTools, check Domain status, and copy a new command if needed."
                else "QTools ADB helper failed")
            kotlin.system.exitProcess(1)
        }
    }
    private fun manualCall(method:String,arg:String,timeout:Long):String{
        require(method in setOf("claim","complete","abort","verifyWireless"))
        val runner=DumpRunner(timeout,4096)
        try{
            // The subprocess is shell UID; only the app's narrow shell-authenticated
            // provider is invoked. Never forward stdout/error or credentials to the terminal.
            return runner.run(listOf("/system/bin/content","call","--user","0","--uri",
                "content://"+ManualActivationPolicy.AUTHORITY,"--method",method,"--arg",arg))
        }catch(_:Exception){error("Command authorization failed")}
        finally{runner.close()}
    }
    private fun manualActivate(apk:String){
        val token=FileInputStream(FileDescriptor.`in`).use{ManualActivationPolicy.readToken(it)}
        val nonce=DaemonWire.random()
        var receipt:ByteArray?=null
        var committed=false
        try{
            val claim=DaemonWire.hex(nonce)+":"+DaemonWire.hex(ManualActivationPolicy.proof(token,nonce))
            val response=manualCall("claim",claim,35000)
            val sealed=ManualActivationPolicy.hex(ManualActivationPolicy.response(response,"payload",
                Regex("[0-9a-f]{"+(ManualActivationPolicy.ENVELOPE_BYTES*2)+"}")),ManualActivationPolicy.ENVELOPE_BYTES)
            val payload=DaemonWire.open(token,"response",sealed.copyOfRange(0,32),nonce,sealed.copyOfRange(32,sealed.size))
            try{
                require(payload.size==ManualActivationPolicy.PAYLOAD_BYTES&&payload[64].toInt() in 0..1)
                receipt=payload.copyOfRange(32,64)
                val key=payload.copyOfRange(0,32)
                try{
                    if(payload[64].toInt()==0){
                        val proc=detached(apk,DaemonActivationPolicy.launchArgs(QToolsDaemonMain::class.java.name))
                        try{
                            proc.outputStream.use{it.write(key);it.flush()}
                            if(proc.waitFor(200,TimeUnit.MILLISECONDS))check(proc.exitValue()==0){"Domain launcher failed"}
                        }catch(e:Exception){runCatching{if(proc.isAlive)proc.destroyForcibly()};throw e}
                    }
                }finally{key.fill(0)}
            }finally{payload.fill(0);sealed.fill(0)}
            val completed=manualCall("complete",DaemonWire.hex(checkNotNull(receipt)),30000)
            check(ManualActivationPolicy.response(completed,"status",Regex("active"))=="active")
            committed=true
            // Opening the exact QTools launcher is best-effort after confirmed activation.
            val runner=DumpRunner(5000,8192)
            try{
                val entry=QToolsAdbLauncher::class.java.name.substringBeforeLast('.')+".MainActivity"
                val result=runner.run(listOf("/system/bin/am","start","--user","0","-a","android.intent.action.MAIN",
                    "-c","android.intent.category.LAUNCHER","-n",ManualActivationPolicy.PACKAGE+"/"+entry))
                check(!result.lineSequence().any{it.trim().startsWith("Error")||it.trim().startsWith("Exception")}){"Activity did not open"}
                println("QTools Domain active. Opening QTools.")
            }catch(_:Exception){println("QTools Domain active. Open QTools manually.")}
            finally{runner.close()}
        }catch(_:Exception){
            // Completion could have succeeded even if the reply was lost. Never kill the
            // candidate after submitting completion: recovery must verify process identity.
            receipt?.let{if(!committed)runCatching{manualCall("abort",DaemonWire.hex(it),3000)}}
            error("Command activation did not confirm; open QTools and check Domain status")
        }finally{token.fill(0);nonce.fill(0);receipt?.fill(0)}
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
