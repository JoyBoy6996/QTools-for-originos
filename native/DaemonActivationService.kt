package com.qtools.originos

import android.content.Context
import android.os.Binder
import android.os.Process
import android.os.SystemClock
import java.io.File
import java.util.concurrent.TimeUnit

/** Short-lived Shizuku UserService. Fixed activation and recovery only. */
class DaemonActivationService(private val context:Context):IDaemonActivationService.Stub(){
    private var lastLaunch:Long?=null
    @Synchronized override fun launch(key:ByteArray):String {
        try{
            check(Process.myUid()==2000&&Binder.getCallingUid()==context.applicationInfo.uid){"Authorized Shizuku shell required"}
            check(context.applicationInfo.uid/100000==0){"Only the Android owner profile is supported"}
            check(android.os.Build.VERSION.SDK_INT>=26){"Daemon activation requires Android 8 or newer"}
            require(key.size==DaemonActivationPolicy.KEY_BYTES){"Invalid activation credential"}
            check(lastLaunch?.let{SystemClock.elapsedRealtime()-it>=DaemonActivationPolicy.START_TIMEOUT_MS}!=false){"Activation already requested; refresh status"}
            val apk=context.applicationInfo.sourceDir
            check(apk.endsWith("/base.apk")&&File(apk).isFile&&File(apk).canRead()){"Installed base APK is not readable"}
            val command=DaemonActivationPolicy.launchArgs(QToolsDaemonMain::class.java.name)
            check(command.take(3).all{File(it).canExecute()}){"Required Android shell utilities are unavailable"}
            val builder=ProcessBuilder(command)
                .directory(File("/data/local/tmp"))
                .redirectOutput(File("/dev/null")).redirectError(File("/dev/null"))
            // Key is passed via stdin, never in argv, environment, script, or output.
            builder.environment().remove("QTOOLS_DAEMON_TOKEN")
            builder.environment()["CLASSPATH"]=apk
            builder.environment()["QTOOLS_DAEMON_APK"]=apk
            val proc=builder.start()
            try{
                proc.outputStream.use{out->out.write(key);out.flush()}
                lastLaunch=SystemClock.elapsedRealtime()
                if(proc.waitFor(200,TimeUnit.MILLISECONDS)){
                    check(proc.exitValue()==0){"Daemon launcher exited with code "+proc.exitValue()}
                }
                // Do not wait for the independent process to finish or kill it on unbind.
                return "Launch requested"
            }catch(e:Exception){
                // Only the exact Process we launched, and only on a startup failure.
                try{if(proc.isAlive)proc.destroyForcibly()}catch(_:Exception){}
                throw e
            }
        }finally{key.fill(0)}
    }
    @Synchronized override fun stopAllDaemons():String{
        check(Process.myUid()==2000&&Binder.getCallingUid()==context.applicationInfo.uid){"Authorized Shizuku shell required"}
        check(context.applicationInfo.uid/100000==0){"Only the Android owner profile is supported"}
        val result=DaemonRecovery.stopAll()
        lastLaunch=null
        return result
    }
    override fun destroy(){kotlin.system.exitProcess(0)}
}
