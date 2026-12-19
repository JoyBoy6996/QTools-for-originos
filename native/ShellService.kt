package com.qtools.originos

import android.content.Context
import android.os.Binder
import android.os.Process
import android.os.SystemClock
import org.json.JSONArray
import org.json.JSONObject
import java.io.InputStream
import java.util.ArrayDeque
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Non-PTY console. Explicit user commands only, with bounded transport and fixed defaults. */
internal class ShellEngine(private val leased:Boolean=false):AutoCloseable{
    private data class Chunk(val seq:Long,val stream:String,val text:String,val bytes:Int)
    private class Job(val process:java.lang.Process,val id:String,val started:Long){
        val chunks=ArrayDeque<Chunk>()
        var sequence=0L;var bytes=0;var dropped=false;var state="running";var exit:Int?=null;var duration=0L
        @Volatile var cancel=false
        @Volatile var lastRead=started
        @Synchronized fun append(stream:String,text:String){
            if(state!="running")return
            val n=text.toByteArray(Charsets.UTF_8).size
            chunks.addLast(Chunk(++sequence,stream,text,n));bytes+=n
            while(bytes>1024*1024||chunks.size>2048){bytes-=chunks.removeFirst().bytes;dropped=true}
        }
        @Synchronized fun result(after:Long):String{
            require(after in 0..sequence){"Invalid output cursor"}
            lastRead=SystemClock.elapsedRealtime()
            val a=JSONArray();var size=0;var cursor=after
            for(c in chunks){
                if(c.seq<=after)continue
                if(size+c.text.length>24000&&a.length()>0)break
                a.put(JSONObject().put("seq",c.seq).put("stream",c.stream).put("text",c.text))
                size+=c.text.length;cursor=c.seq
            }
            return JSONObject().put("id",id).put("state",state).put("exit",exit?:JSONObject.NULL)
                .put("durationMs",if(state=="running")SystemClock.elapsedRealtime()-started else duration)
                .put("cursor",cursor).put("more",cursor<sequence)
                .put("truncated",dropped&&after<(chunks.peekFirst()?.seq?:1)-1)
                .put("chunks",a).toString()
        }
        @Synchronized fun finish(status:String,code:Int?){
            state=status;exit=code;duration=SystemClock.elapsedRealtime()-started
        }
    }
    private val execution=Executors.newSingleThreadExecutor()
    private val drains=Executors.newFixedThreadPool(2)
    @Volatile private var job:Job?=null
    @Volatile private var closed=false
    private fun drain(j:Job,stream:String,input:InputStream){
        try{input.bufferedReader(Charsets.UTF_8).use{r->val buf=CharArray(2048);while(true){val n=r.read(buf);if(n<0)break;j.append(stream,String(buf,0,n))}}}
        catch(e:Exception){if(!j.cancel)j.append("stderr","\n[Output stream ended: "+(e.message?:"unavailable")+"]\n")}
    }
    @Synchronized fun start(command:String,id:String=UUID.randomUUID().toString()):String{
        require(id.matches(Regex("[0-9a-f-]{36}")));check(!closed){"Shell closed"};require(android.os.Build.VERSION.SDK_INT>=26){"Streaming shell requires Android 8 or newer"};require(command.isNotBlank()&&command.length<=16384&&!command.contains('\u0000')){"Enter a command up to 16384 characters"}
        check(job?.id!=id){"Command already submitted"}
        check(job?.let{synchronized(it){it.state=="running"}}!=true){"A command is already running"}
        val builder=ProcessBuilder("/system/bin/sh","-c",command).directory(java.io.File("/data/local/tmp"))
        // Never pass Domain activation credentials or its app_process environment to a command.
        builder.environment().keys.removeAll{it=="CLASSPATH"||it.startsWith("QTOOLS_")}
        val proc=builder.start()
        try{proc.outputStream.close()}catch(e:Exception){proc.destroyForcibly();throw e}
        val j=Job(proc,id,SystemClock.elapsedRealtime());job=j
        try{execution.execute{
            var state="finished";var exit:Int?=null
            try{
                val out=drains.submit{drain(j,"stdout",proc.inputStream)}
                val err=drains.submit{drain(j,"stderr",proc.errorStream)}
                val done=if(!leased)proc.waitFor(30,TimeUnit.SECONDS) else {
                    var exited=false
                    while(SystemClock.elapsedRealtime()-j.started<30_000L&&SystemClock.elapsedRealtime()-j.lastRead<8_000L&&!j.cancel){
                        if(proc.waitFor(250,TimeUnit.MILLISECONDS)){exited=true;break}
                    }
                    if(!exited&&SystemClock.elapsedRealtime()-j.lastRead>=8_000L)j.cancel=true
                    exited||!proc.isAlive
                }
                if(!done){state="timeout";proc.destroyForcibly();proc.waitFor(2,TimeUnit.SECONDS)}
                if(j.cancel)state="cancelled"
                if(!proc.isAlive)exit=proc.exitValue()
                try{out.get(2,TimeUnit.SECONDS);err.get(2,TimeUnit.SECONDS)}
                catch(_:Exception){j.append("stderr","\n[Output drain deadline reached; descendant processes may still be running.]\n");out.cancel(true);err.cancel(true);if(state=="finished")state="incomplete"}
            }catch(e:Exception){state="failed";j.append("stderr","\n"+(e.message?:"Shell execution failed")+"\n")}
            finally{
                if(proc.isAlive)proc.destroyForcibly()
                if(j.cancel)state="cancelled"
                j.finish(state,exit)
            }
        }}catch(e:Exception){proc.destroyForcibly();j.finish("failed",null);throw e}
        return j.result(0)
    }
    fun busy():Boolean=job?.let{synchronized(it){it.state=="running"}}==true
    fun read(id:String,after:Long):String{require(after>=0);val j=job?:error("No command");require(j.id==id){"Command expired"};return j.result(after)}
    fun cancel(id:String){val j=job?:return;if(j.id==id){j.cancel=true;if(j.process.isAlive)j.process.destroyForcibly()}}
    @Synchronized override fun close(){closed=true;job?.let{it.cancel=true;it.process.destroyForcibly()};execution.shutdownNow();drains.shutdownNow()}
}

/** Shizuku adapter retains its caller-UID check. Domain uses the same engine
 * only behind its authenticated loopback protocol. */
class ShellService(private val context:Context):IShellService.Stub(){
    private val engine=ShellEngine()
    private fun guard(){check(Process.myUid()==2000){"Start Shizuku through wireless debugging (shell UID 2000)"};check(Binder.getCallingUid()==context.applicationInfo.uid){"Unauthorized caller"}}
    override fun identity():String{guard();return JSONObject().put("uid",Process.myUid()).toString()}
    override fun start(command:String):String{guard();return engine.start(command)}
    override fun read(id:String,after:Long):String{guard();return engine.read(id,after)}
    override fun cancel(id:String){guard();engine.cancel(id)}
    override fun destroy(){engine.close();kotlin.system.exitProcess(0)}
}
