package com.qtools.originos

import android.content.Context
import android.os.Looper
import android.os.Process
import org.lsposed.hiddenapibypass.HiddenApiBypass
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit

/** Lazy, isolated context setup. No app-data access or Application.onCreate. */
internal class DaemonPackageContext(private val owner:Int,private val apk:String){
    private var task:FutureTask<Context>?=null
    @Volatile private var workerLooper:Looper?=null
    @Synchronized fun close(){
        task?.cancel(true)
        val looper=workerLooper
        // Android's main Looper cannot be quit. The daemon process itself exits
        // after STOP; a non-main context Looper can be released explicitly.
        if(looper!=null&&looper!==Looper.getMainLooper())try{looper.quitSafely()}catch(_:Exception){}
    }
    @Synchronized fun get():Context{
        check(Process.myUid()==2000)
        val future=task?:FutureTask<Context>{
            check(HiddenApiBypass.addHiddenApiExemptions("Landroid/app/ActivityThread;")){"Package context API unavailable"}
            val type=Class.forName("android.app.ActivityThread")
            val thread=type.getMethod("systemMain").invoke(null)
            val system=type.getMethod("getSystemContext").invoke(thread) as Context
            val ctx=system.createPackageContext("com.qtools"+".originos",0)
            check(ctx.applicationInfo.uid==owner&&ctx.applicationInfo.sourceDir==apk){"Package context identity mismatch"}
            ctx
        }.also{pending->
            task=pending
            Thread({
                try{
                    if(Looper.myLooper()==null){
                        if(Looper.getMainLooper()==null)Looper.prepareMainLooper() else Looper.prepare()
                    }
                    workerLooper=Looper.myLooper()
                    pending.run()
                    if(!pending.isCancelled&&runCatching{pending.get()}.isSuccess)Looper.loop()
                }catch(_:Throwable){pending.cancel(false)}
                finally{workerLooper=null}
            },"qtools-package-context").apply{isDaemon=true;start()}
        }
        return try{future.get(8,TimeUnit.SECONDS)}
        catch(e:Exception){throw IllegalStateException("Daemon package context unavailable; check Domain and retry App Manager",e)}
    }
}
