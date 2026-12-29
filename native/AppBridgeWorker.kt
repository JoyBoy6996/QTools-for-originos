package com.qtools.originos

import android.os.Process
import org.json.JSONObject

/** Runs in a child process so STOP causes Binder death without stopping Domain. */
object AppBridgeWorker {
    @JvmStatic fun main(args:Array<String>){
        val writer=java.io.FileOutputStream(java.io.FileDescriptor.out).bufferedWriter(Charsets.UTF_8)
        fun send(result:JSONObject){writer.write(result.toString());writer.newLine();writer.flush()}
        var context:DaemonPackageContext?=null
        var bridge:AppBridgeHandshake?=null
        try{
            check(Process.myUid()==2000&&args.size==2&&android.os.Build.VERSION.SDK_INT>=30){"Android 11+ shell required"}
            val owner=args[0].toInt()
            val apk=args[1]
            check(DaemonContinuity.installed()==DaemonContinuity.Installed(apk,owner))
            context=DaemonPackageContext(owner,apk)
            val manager=context.get()
            val shell=manager.createPackageContext("com.android.shell",0)
            check(shell.applicationInfo.uid==2000)
            val service=AppBridgeHandshake(shell,manager.packageName)
            bridge=service
            send(JSONObject().put("ok",true).put("ready",true))
            val input=java.io.FileInputStream(java.io.FileDescriptor.`in`).bufferedReader(Charsets.UTF_8)
            while(true){
                val line=input.readLine()?:break
                val result=try{
                    require(line.length<=4096)
                    val request=JSONObject(line)
                    val op=request.getString("op")
                    val value=request.optString("value")
                    val response=when(op){
                        "status"->service.status()
                        "connect"->service.deliver(value)
                        "authorize"->service.authorize(value)
                        "clear"->service.clearEvents()
                        "allow"->service.decision(value,true)
                        "deny"->service.decision(value,false)
                        "stop"->"Stopped"
                        else->error("Unsupported Bridge operation")
                    }
                    JSONObject().put("ok",true).put("value",response)
                }catch(e:Exception){JSONObject().put("ok",false).put("error",(e.message?:"Bridge error").take(250))}
                send(result)
                if(runCatching{JSONObject(line).getString("op")=="stop"}.getOrDefault(false))break
            }
        }catch(e:Exception){
            runCatching{send(JSONObject().put("ok",false).put("error",(e.message?:"Bridge startup failed").take(250)))}
        }finally{
            runCatching{bridge?.close()};runCatching{context?.close()}
        }
        kotlin.system.exitProcess(0)
    }
}
