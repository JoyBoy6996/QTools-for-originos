package com.qtools.originos

import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.json.JSONArray
import org.json.JSONObject

/** Only reached through the existing authenticated Domain control connection. */
internal class AppBridgeSupervisor(private val owner:Int,private val apk:String):AutoCloseable {
    private var worker:java.lang.Process?=null
    private var input:java.io.BufferedReader?=null
    private var output:java.io.BufferedWriter?=null
    private var reader:java.util.concurrent.ExecutorService?=null
    @Synchronized fun request(op:String,value:String):String {
        require(op in setOf("start","stop","status","connect","authorize","allow","deny","clear"))
        if(op=="stop"){close();return "Stopped"}
        if(op=="start"){
            if(worker?.isAlive==true)return "Already active"
            close()
            val builder=ProcessBuilder("/system/bin/app_process","/system/bin","--nice-name=qtools_app_bridge",AppBridgeWorker::class.java.name,owner.toString(),apk)
                .directory(File("/data/local/tmp")).redirectError(File("/dev/null"))
            val env=builder.environment()
            env.keys.filter{it.startsWith("QTOOLS_")}.toList().forEach{env.remove(it)}
            env["CLASSPATH"]=apk
            try{
                val child=builder.start();worker=child
                input=child.inputStream.bufferedReader(Charsets.UTF_8)
                output=child.outputStream.bufferedWriter(Charsets.UTF_8)
                reader=Executors.newSingleThreadExecutor{r->Thread(r,"qtools-bridge-control").apply{isDaemon=true}}
                val ready=read(22)
                check(ready.optBoolean("ok")&&ready.optBoolean("ready")){ready.optString("error","Bridge startup failed")}
                // Require manager/profile checks before reporting active.
                exchange("status","")
                return "Bridge active"
            }catch(e:Exception){close();throw e}
        }
        if(worker?.isAlive!=true){
            close()
            if(op=="status")return JSONObject().put("active",false).put("mode","shell_v13").put("sessions",JSONArray()).toString()
            error("Start App Bridge first")
        }
        return exchange(op,value)
    }
    private fun exchange(op:String,value:String):String{
        val reply=try{
            val line=JSONObject().put("op",op).put("value",value).toString()
            require(line.length<=4096)
            checkNotNull(output).apply{write(line);newLine();flush()}
            read(if(op=="connect")12 else 7)
        }catch(e:Exception){close();throw e}
        check(reply.optBoolean("ok")){reply.optString("error","Bridge rejected request")}
        return reply.getString("value")
    }
    private fun read(seconds:Long):JSONObject {
        val current=checkNotNull(input)
        val future=checkNotNull(reader).submit<String>{current.readLine()?:error("Bridge disconnected")}
        val line=future.get(seconds,TimeUnit.SECONDS)
        require(line.length<=65536)
        return JSONObject(line)
    }
    @Synchronized override fun close(){
        val child=worker
        worker=null
        // Close control writer to cause EOF, then terminate only this child.
        runCatching{output?.close()};output=null
        if(child!=null){
            runCatching{if(!child.waitFor(2000,TimeUnit.MILLISECONDS)){child.destroyForcibly();child.waitFor(500,TimeUnit.MILLISECONDS)}}
        }
        reader?.shutdownNow();reader=null
        runCatching{input?.close()};input=null
    }
}
