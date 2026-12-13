package com.qtools.originos

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import org.json.JSONObject
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit

/** Only the native engine handler may access BatteryStore or BatteryEngine state. */
internal object QpeBatteryRpc{
    fun execute(c:Context,method:String,a:Bundle):String{
        check(QpeProcess.isEngine(c))
        val engine=BatteryEngine.get(c)
        val task=FutureTask<String>{
            when(method){
                "battery.snapshot"->engine.snapshot().toString()
                "battery.visible"->{
                    val visible=a.getBoolean("visible")
                    engine.setVisible(visible)
                    val snapshot=engine.snapshot()
                    if(visible&&a.getBoolean("allowStart")&&!snapshot.optBoolean("service")&&
                        snapshot.getJSONObject("options").optString("mode")=="continuous"){
                        runCatching{start(c)}
                    }
                    snapshot.toString()
                }
                "battery.configure"->{
                    val config=JSONObject(requireNotNull(a.getString("raw")))
                    val prior=engine.snapshot().getJSONObject("options")
                    val requested=config.optString("mode",prior.getString("mode"))
                    require(requested in setOf("off","efficient","continuous","manual"))
                    val needs=BatteryMath.monitoringMode(requested)=="continuous"
                    if(needs)check(a.getBoolean("allowStart")){"Open Battery Monitor before starting the service"}
                    engine.config(config)
                    if(needs){
                        try{if(!engine.snapshot().optBoolean("service"))start(c)}
                        catch(e:Exception){engine.config(JSONObject().put("mode","off").put("overlay",false));throw e}
                    }else c.stopService(Intent(c,BatteryMonitorService::class.java))
                    engine.snapshot().toString()
                }
                "battery.history"->engine.history(a.getBoolean("plugged"),a.getString("id")).toString()
                "battery.refreshSessionUsage"->engine.refreshSessionUsage(requireNotNull(a.getString("id"))).toString()
                "battery.estimates"->engine.estimates().toString()
                "battery.health"->engine.health().toString()
                "battery.period"->engine.period(requireNotNull(a.getString("key"))).toString()
                "battery.clear"->{engine.clear();"true"}
                "battery.backup"->engine.backup().absolutePath
                "battery.restore"->engine.restore(Uri.parse(requireNotNull(a.getString("uri")))).toString()
                "battery.export"->engine.export(requireNotNull(a.getString("id")),requireNotNull(a.getString("format"))).absolutePath
                else->throw IllegalArgumentException("Unsupported battery operation")
            }
        }
        check(engine.post{task.run()}){"Battery worker unavailable"}
        try{return task.get(60,TimeUnit.SECONDS)}
        catch(e:java.util.concurrent.ExecutionException){throw IllegalStateException(e.cause?.message?:"Battery operation failed",e.cause)}
        catch(e:java.util.concurrent.TimeoutException){task.cancel(false);throw IllegalStateException("Battery operation timed out; outcome may be uncertain",e)}
        catch(e:InterruptedException){task.cancel(false);Thread.currentThread().interrupt();throw e}
    }
    private fun start(c:Context){
        val i=Intent(c,BatteryMonitorService::class.java)
        if(Build.VERSION.SDK_INT>=26)c.startForegroundService(i)else c.startService(i)
    }
}
