package com.qtools.originos

import android.content.Context
import android.os.Binder
import org.json.JSONObject
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/** One lightweight worker per existing provider, only while a session is known.
 * Reconciles session identity and expiry; native expiry is independent of the worker. */
internal class CoreSyncRuntime(private val owner:Int,private val provider:String):AutoCloseable {
    private val scheduler=Executors.newSingleThreadScheduledExecutor{r->Thread(r,"qtools-coresync").apply{isDaemon=true}}
    private var task:ScheduledFuture<*>?=null
    private var failures=0
    @Synchronized fun exchange(raw:String):String {
        val result=CoreSyncShell(owner,provider).use{it.exchange(raw)}
        val j=JSONObject(result)
        if(j.optString("state")!="idle"&&j.optString("ownerProvider")==provider&&task==null){failures=0;schedule()}
        if(j.optString("state")=="idle"){task?.cancel(false);task=null}
        return result
    }
    @Synchronized private fun schedule(){
        task=scheduler.schedule({
            synchronized(this){
                task=null
                // A concurrent provider operation may briefly hold the journal.
                val outcome=runCatching{CoreSyncShell(owner,provider).use{it.watchdog()}}
                failures=if(outcome.isSuccess)0 else failures+1
                val ongoing=outcome.getOrDefault(failures<4)
                if(ongoing&&!scheduler.isShutdown)schedule()
            }
        },15,TimeUnit.SECONDS)
    }
    @Synchronized override fun close(){task?.cancel(false);task=null;scheduler.shutdownNow()}
}
class CoreSyncService(context:Context):ICoreSyncService.Stub(){
    private val owner=context.applicationInfo.uid
    private val runtime=CoreSyncRuntime(owner,"Shizuku")
    override fun exchange(raw:String):String{
        check(Binder.getCallingUid()==owner){"Unauthorized caller"}
        return runtime.exchange(raw)
    }
    override fun destroy(){runtime.close();kotlin.system.exitProcess(0)}
}
