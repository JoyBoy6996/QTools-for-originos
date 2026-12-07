package com.qtools.originos

import android.content.Context
import android.net.LocalSocket
import android.net.LocalSocketAddress
import android.os.Process
import android.os.SystemClock
import android.util.AtomicFile
import org.json.JSONObject
import java.io.EOFException
import java.io.File
import java.io.FileNotFoundException
import java.net.SocketTimeoutException
import java.util.concurrent.ExecutionException
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

internal object DaemonKey {
    private fun file(c:Context)=AtomicFile(File(c.noBackupFilesDir,"qtools-daemon-key-v1"))
    @Synchronized fun read(c:Context):ByteArray=DaemonWire.key(String(file(c).readFully(),Charsets.US_ASCII))
    @Synchronized fun getOrCreate(c:Context):ByteArray {
        try{return read(c)}catch(_:FileNotFoundException){}
        val key=DaemonWire.random()
        val storage=file(c)
        val out=storage.startWrite()
        try{out.write(DaemonWire.hex(key).toByteArray(Charsets.US_ASCII));storage.finishWrite(out)}
        catch(e:Exception){storage.failWrite(out);throw e}
        return key
    }
    @Synchronized fun clearAfterStop(c:Context){
        val storage=file(c)
        storage.delete()
        check(!storage.baseFile.exists()){"Could not clear activation key"}
    }
}
internal object DaemonProvider {
    private var gameBusy=false
    fun selected(c:Context)=c.getSharedPreferences("qtools_privilege",Context.MODE_PRIVATE).getBoolean("daemon",false)
    @Synchronized fun set(c:Context,daemon:Boolean,offlineSwitch:Boolean=false) {
        check(!gameBusy){"Finish the Game Mode operation before switching"}
        save(c,daemon,offlineSwitch)
    }
    // Activation holds the same exclusive mutation gate until authentication succeeds.
    @Synchronized fun selectActivated(c:Context){
        check(gameBusy){"Activation gate is not held"}
        save(c,true,false)
    }
    private fun save(c:Context,daemon:Boolean,offlineSwitch:Boolean){
        val notBefore=if(offlineSwitch)SystemClock.elapsedRealtime()+20000 else 0L
        check(c.getSharedPreferences("qtools_privilege",Context.MODE_PRIVATE).edit().putBoolean("daemon",daemon).putLong("notBefore",notBefore).commit()){"Could not save provider"}
    }
    fun checkMonitorStart(c:Context){
        val remaining=c.getSharedPreferences("qtools_privilege",Context.MODE_PRIVATE).getLong("notBefore",0)-SystemClock.elapsedRealtime()
        check(remaining !in 1L..20000L){"Wait for the prior daemon monitor lease to expire, then retry"}
    }
    @Synchronized fun beginGame(){check(!gameBusy);gameBusy=true}
    @Synchronized fun endGame(){gameBusy=false}
}
internal object DaemonSocketIO {
    fun deadline(ms:Long)=SystemClock.elapsedRealtime()+ms
    fun read(s:LocalSocket,size:Int,end:Long):ByteArray {
        require(size in 1..DaemonWire.MAX_REPLY)
        val b=ByteArray(size);var at=0
        while(at<size){
            val left=end-SystemClock.elapsedRealtime()
            if(left<=0)throw SocketTimeoutException("Daemon read deadline")
            s.soTimeout=left.coerceIn(1,Int.MAX_VALUE.toLong()).toInt()
            val n=s.inputStream.read(b,at,size-at)
            if(n<=0)throw EOFException("Daemon disconnected")
            at+=n
        }
        return b
    }
    fun frame(s:LocalSocket,max:Int,end:Long)=read(s,DaemonWire.length(read(s,4,end),max),end)
    fun write(s:LocalSocket,vararg parts:ByteArray) {
        val out=s.outputStream
        for(p in parts)out.write(p)
        out.flush()
    }
}
internal class DaemonClient(private val context:Context) {
    // Local connect lacks a portable timeout. Bound workers, reject excess work,
    // and prevent a delayed connection from transmitting a stale request.
    private companion object {
        val pool=ThreadPoolExecutor(0,2,30,TimeUnit.SECONDS,SynchronousQueue<Runnable>(),
            {r->Thread(r,"qtools-daemon-ipc").apply{isDaemon=true}},ThreadPoolExecutor.AbortPolicy())
    }
    fun call(op:String,args:JSONObject=JSONObject(),timeoutOverrideMs:Long?=null):String {
        require(op in DaemonWire.operations)
        check(Process.myUid()/100000==0){"Daemon supports the Android owner profile only"}
        val timeout=timeoutOverrideMs?:if(op.startsWith("game."))95000L else 12000L
        require(timeout in 1L..95000L)
        val sendBy=DaemonSocketIO.deadline(minOf(5000L,timeout))
        val end=DaemonSocketIO.deadline(timeout)
        val task=pool.submit<String>{exchange(op,args,sendBy,end)}
        try{return task.get(timeout,TimeUnit.MILLISECONDS)}
        catch(e:ExecutionException){throw (e.cause?:e)}
        catch(e:TimeoutException){task.cancel(true);throw SocketTimeoutException("Daemon request deadline; outcome may be uncertain")}
        catch(e:InterruptedException){task.cancel(true);Thread.currentThread().interrupt();throw e}
    }
    private fun exchange(op:String,args:JSONObject,sendBy:Long,end:Long):String {
        check(SystemClock.elapsedRealtime()<sendBy&&!Thread.currentThread().isInterrupted){"Daemon connection deadline"}
        val key=DaemonKey.read(context)
        try {
            val request=JSONObject().put("version",DaemonWire.VERSION).put("op",op)
                .put("apk",context.applicationInfo.sourceDir).put("args",args).toString().toByteArray(Charsets.UTF_8)
            val length=DaemonWire.header(request.size,DaemonWire.MAX_REQUEST)
            LocalSocket().use{s->
                s.connect(LocalSocketAddress(DaemonWire.SOCKET,LocalSocketAddress.Namespace.ABSTRACT))
                check(s.peerCredentials.uid==2000){"Unexpected daemon peer UID"}
                val sn=DaemonSocketIO.read(s,DaemonWire.NONCE,minOf(sendBy,DaemonSocketIO.deadline(3000)))
                val cn=DaemonWire.random()
                check(SystemClock.elapsedRealtime()<sendBy&&!Thread.currentThread().isInterrupted){"Daemon connection deadline"}
                s.soTimeout=3000
                DaemonSocketIO.write(s,cn,length,request,DaemonWire.tag(key,"request",sn,cn,request))
                val reply=DaemonSocketIO.frame(s,DaemonWire.MAX_REPLY,end)
                val tag=DaemonSocketIO.read(s,DaemonWire.NONCE,end)
                check(DaemonWire.equal(tag,DaemonWire.tag(key,"response",sn,cn,request,reply))){"Daemon authentication failed"}
                val json=JSONObject(String(reply,Charsets.UTF_8))
                check(json.getInt("version")==DaemonWire.VERSION){"Daemon version mismatch"}
                check(json.getBoolean("ok")){json.optString("error","Daemon request failed")}
                return json.getString("value")
            }
        }finally{key.fill(0)}
    }
    fun status(timeoutMs:Long?=null)=JSONObject(call("status",timeoutOverrideMs=timeoutMs)).also{
        check(it.getInt("uid")==2000&&it.getInt("protocol")==DaemonWire.VERSION){"Daemon identity mismatch"}
    }
}
internal class DaemonFpsProxy(private val client:DaemonClient):IQToolsService.Stub(){
    override fun layers()=client.call("fps.layers")
    override fun captureFrameTimes(packageName:String):String=error("Use Shizuku for the legacy capture diagnostic")
    override fun startMonitoring(packageName:String)=client.call("fps.start",JSONObject().put("pkg",packageName))
    override fun startAutoMonitoring(gamePackages:Array<String>)=client.call("fps.auto",JSONObject().put("packages",org.json.JSONArray(gamePackages)))
    override fun startSystemMonitoring()=client.call("fps.system")
    override fun monitorSnapshot()=client.call("fps.snapshot")
    override fun stopMonitoring()=client.call("fps.stop")
    override fun recordingStart(minutes:Int)=client.call("fps.record",JSONObject().put("minutes",minutes))
    override fun recordingStop()=client.call("fps.recordStop")
    override fun completedSegments(after:Int,before:Int)=client.call("fps.segments",JSONObject().put("after",after).put("before",before))
    override fun timeStats(packageName:String)=client.call("fps.timeStats",JSONObject().put("pkg",packageName))
    override fun destroy(){client.call("fps.stop")}
}
internal class DaemonGameProxy(private val client:DaemonClient):IGameModeService.Stub(){
    override fun inspect(pkg:String)=client.call("game.inspect",JSONObject().put("pkg",pkg))
    override fun apply(pkg:String,mode:String,fps:Int,scale:Int)=client.call("game.apply",JSONObject().put("pkg",pkg).put("mode",mode).put("fps",fps).put("scale",scale))
    override fun reset(pkg:String)=client.call("game.reset",JSONObject().put("pkg",pkg))
    override fun destroy(){}
}
