package com.qtools.originos

import android.content.Context
import java.net.Socket
import java.net.InetSocketAddress
import java.net.InetAddress
import java.net.Proxy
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
    private var gateContext:Context?=null
    private var gateFile:java.io.RandomAccessFile?=null
    private var gateLock:java.nio.channels.FileLock?=null
    fun initialize(c:Context){gateContext=c}
    fun selected(c:Context):Boolean=if(QpeProcess.isEngine(c))prefs(c).getBoolean("daemon",false)
        else QpeProcess.call(c,"provider.get").getBoolean("daemon")
    private fun prefs(c:Context)=c.getSharedPreferences("qtools_privilege",Context.MODE_PRIVATE)
    internal fun persistSelection(c:Context,daemon:Boolean,notBefore:Long){
        check(QpeProcess.isEngine(c))
        check(prefs(c).edit().putBoolean("daemon",daemon).putLong("notBefore",notBefore).commit()){"Could not save provider"}
    }
    internal fun notBefore(c:Context):Long=if(QpeProcess.isEngine(c))prefs(c).getLong("notBefore",0L)
        else QpeProcess.call(c,"provider.get").getLong("notBefore")
    @Synchronized fun set(c:Context,daemon:Boolean,offlineSwitch:Boolean=false) {
        beginGame()
        try{save(c,daemon,offlineSwitch)}finally{endGame()}
    }
    // Activation holds the same exclusive mutation gate until authentication succeeds.
    @Synchronized fun selectActivated(c:Context){
        check(gameBusy){"Activation gate is not held"}
        save(c,true,false)
    }
    private fun save(c:Context,daemon:Boolean,offlineSwitch:Boolean){
        if(selected(c)!=daemon)CoreSyncProviderGuard.checkSwitch(c)
        val notBefore=if(offlineSwitch)SystemClock.elapsedRealtime()+20000 else 0L
        if(QpeProcess.isEngine(c))persistSelection(c,daemon,notBefore)
        else QpeProcess.call(c,"provider.set",android.os.Bundle().apply{putBoolean("daemon",daemon);putLong("notBefore",notBefore)})
    }
    fun checkMonitorStart(c:Context){
        val remaining=notBefore(c)-SystemClock.elapsedRealtime()
        check(remaining !in 1L..20000L){"Wait for the prior daemon monitor lease to expire, then retry"}
    }
    @Synchronized fun beginGame(){
        check(!gameBusy){"Another privilege operation is active; retry after it finishes"}
        val c=checkNotNull(gateContext){"Privilege gate not initialized"}
        val file=java.io.RandomAccessFile(File(c.noBackupFilesDir,"qpe-privilege.lock"),"rw")
        try{
            val lock=file.channel.tryLock()?:error("Another privilege operation is active; retry after it finishes")
            gateFile=file;gateLock=lock;gameBusy=true
        }catch(e:Exception){file.close();throw e}
    }
    @Synchronized fun endGame(){
        try{gateLock?.release()}finally{
            try{gateFile?.close()}finally{gateLock=null;gateFile=null;gameBusy=false}
        }
    }
}
internal object DaemonSocketIO {
    fun deadline(ms:Long)=SystemClock.elapsedRealtime()+ms
    fun read(s:Socket,size:Int,end:Long):ByteArray {
        require(size in 1..(DaemonWire.MAX_REPLY+DaemonWire.GCM_TAG_BYTES))
        val b=ByteArray(size);var at=0
        while(at<size){
            val left=end-SystemClock.elapsedRealtime()
            if(left<=0)throw SocketTimeoutException("Daemon read deadline")
            s.soTimeout=left.coerceIn(1,Int.MAX_VALUE.toLong()).toInt()
            val n=s.getInputStream().read(b,at,size-at)
            if(n<=0)throw EOFException("Daemon disconnected")
            at+=n
        }
        return b
    }
    fun frame(s:Socket,max:Int,end:Long)=read(s,DaemonWire.length(read(s,4,end),max),end)
    fun write(s:Socket,vararg parts:ByteArray) {
        val out=s.getOutputStream()
        for(p in parts)out.write(p)
        out.flush()
    }
}
internal class DaemonUpdatePending(message:String,cause:Throwable?=null):IllegalStateException(message,cause)
internal class DaemonClient(private val context:Context) {
    // Bounded loopback I/O, no proxy, no remote address or queued requests.
    private companion object {
        val handoverLock=Any()
        @Volatile var handoverRunning=false
        var retryAfter=0L
        var lastHandoverError="Update handover is settling"
        val pool=ThreadPoolExecutor(0,2,30,TimeUnit.SECONDS,SynchronousQueue<Runnable>(),
            {r->Thread(r,"qtools-daemon-ipc").apply{isDaemon=true}},ThreadPoolExecutor.AbortPolicy())
        // Slow app/game/file operations cannot occupy FPS/control or FI heartbeat slots.
        val toolPool=ThreadPoolExecutor(0,2,15,TimeUnit.SECONDS,SynchronousQueue<Runnable>(),
            {r->Thread(r,"qtools-daemon-tool-ipc").apply{isDaemon=true}},ThreadPoolExecutor.AbortPolicy())
        val framePool=ThreadPoolExecutor(0,1,15,TimeUnit.SECONDS,SynchronousQueue<Runnable>(),
            {r->Thread(r,"qtools-daemon-frame-ipc").apply{isDaemon=true}},ThreadPoolExecutor.AbortPolicy())
        // Hardware cannot occupy either of the two existing control sockets.
        val hardwarePool=ThreadPoolExecutor(0,1,30,TimeUnit.SECONDS,SynchronousQueue<Runnable>(),
            {r->Thread(r,"qtools-daemon-hardware-ipc").apply{isDaemon=true}},ThreadPoolExecutor.AbortPolicy())
        // App CPU accounting must not consume a control or hardware client slot.
        val cpuAppsPool=ThreadPoolExecutor(0,1,15,TimeUnit.SECONDS,SynchronousQueue<Runnable>(),
            {r->Thread(r,"qtools-daemon-cpu-apps-ipc").apply{isDaemon=true}},ThreadPoolExecutor.AbortPolicy())
        val tweaksPool=ThreadPoolExecutor(0,1,15,TimeUnit.SECONDS,SynchronousQueue<Runnable>(),
            {r->Thread(r,"qtools-daemon-tweaks-ipc").apply{isDaemon=true}},ThreadPoolExecutor.AbortPolicy())
        // Console output polling must not consume performance/control client slots.
        val shellPool=ThreadPoolExecutor(0,1,15,TimeUnit.SECONDS,SynchronousQueue<Runnable>(),
            {r->Thread(r,"qtools-daemon-shell-ipc").apply{isDaemon=true}},ThreadPoolExecutor.AbortPolicy())
        val compilerPool=ThreadPoolExecutor(0,2,15,TimeUnit.SECONDS,SynchronousQueue<Runnable>(),
            {r->Thread(r,"qtools-daemon-compiler-ipc").apply{isDaemon=true}},ThreadPoolExecutor.AbortPolicy())
        val ramReadPool=ThreadPoolExecutor(0,1,15,TimeUnit.SECONDS,SynchronousQueue<Runnable>(),
            {r->Thread(r,"qtools-daemon-ram-read-ipc").apply{isDaemon=true}},ThreadPoolExecutor.AbortPolicy())
    }
    private class UpdateRequired:IllegalStateException("Installed QTools update requires Domain handover")
    // Retry an operation only after the old Domain explicitly rejected it before dispatch.
    // An ordinary socket failure is never treated as permission to replay a mutation.
    fun call(op:String,args:JSONObject=JSONObject(),timeoutOverrideMs:Long?=null):String {
        require(op in DaemonWire.operations&&op!=DaemonContinuityPolicy.OP)
        if(handoverRunning)synchronized(handoverLock){}
        try{return rawCall(op,args,timeoutOverrideMs)}
        catch(e:UpdateRequired){
            try{
                synchronized(handoverLock){
                    handoverRunning=true
                    try{
                        java.io.RandomAccessFile(File(context.noBackupFilesDir,"qtools-domain-handover.lock"),"rw").use{file->
                            val lock=file.channel.tryLock()?:throw DaemonUpdatePending("Domain update is already running; refresh status")
                            try{ensureCurrentDomain()}finally{lock.release()}
                        }
                    }finally{handoverRunning=false}
                }
            }catch(pending:DaemonUpdatePending){throw pending}
            catch(e:InterruptedException){throw e}
            catch(failure:Exception){throw DaemonUpdatePending(failure.message?:"Automatic Domain update pending",failure)}
            try{return rawCall(op,args,timeoutOverrideMs)}
            catch(changed:UpdateRequired){throw DaemonUpdatePending("QTools was updated again; refresh Domain status",changed)}
        }
    }
    private fun ensureCurrentDomain(){
        // Another thread may have completed the switch while we waited.
        try{verifiedStatus(rawCall("status",JSONObject(),2500));return}
        catch(_:UpdateRequired){}
        if(SystemClock.elapsedRealtime()<retryAfter)throw DaemonUpdatePending(lastHandoverError)
        try{
            // Only a verified update rejection reaches this fixed, authenticated operation.
            // No path, command, token, or other arguments supplied by the UI.
            try{rawCall(DaemonContinuityPolicy.OP,JSONObject(),DaemonContinuityPolicy.REQUEST_MS)}
            catch(e:SocketTimeoutException){
                // The old server may already have accepted the handover. Observe
                // status rather than sending a second handover request.
            }catch(e:EOFException){
                // A disconnected acknowledgement is similarly uncertain.
            }
            val deadline=SystemClock.elapsedRealtime()+DaemonContinuityPolicy.VERIFY_MS
            while(SystemClock.elapsedRealtime()<deadline){
                val remaining=deadline-SystemClock.elapsedRealtime()
                if(remaining<=0)break
                try{verifiedStatus(rawCall("status",JSONObject(),minOf(2500L,remaining)));return}
                catch(e:InterruptedException){throw e}
                catch(_:Exception){}
                Thread.sleep(minOf(350L,(deadline-SystemClock.elapsedRealtime()).coerceAtLeast(0L)))
            }
            error("Updated Domain did not reconnect. Refresh status or use Recovery.")
        }catch(e:Exception){
            lastHandoverError=(e.message?:"Domain handover unavailable").take(200)
            retryAfter=SystemClock.elapsedRealtime()+DaemonContinuityPolicy.RETRY_MS
            if(e is InterruptedException)throw e
            throw DaemonUpdatePending(lastHandoverError,e)
        }
    }
    private fun rawCall(op:String,args:JSONObject,timeoutOverrideMs:Long?):String {
        require(op in DaemonWire.operations)
        check(Process.myUid()/100000==0){"Daemon supports the Android owner profile only"}
        val timeout=timeoutOverrideMs?:if(op.startsWith("game.")||op.startsWith("package."))95000L else 12000L
        require(timeout in 1L..95000L)
        val sendBy=DaemonSocketIO.deadline(minOf(5000L,timeout))
        val end=DaemonSocketIO.deadline(timeout)
        val socket=Socket(Proxy.NO_PROXY)
        val executor=when(op){"hardware","hardware.batch"->hardwarePool;"cpu.apps"->cpuAppsPool;"ram.processes"->ramReadPool;"tweaks.exchange"->tweaksPool;"shell.identity","shell.start","shell.read","shell.cancel","shell.ack"->shellPool;"compiler.capabilities","compiler.inspect","compiler.start","compiler.poll","compiler.cancel"->compilerPool;"frame.heartbeat"->framePool
            else->if(op.startsWith("game.")||op.startsWith("package.")||op.startsWith("file.")||
                op.startsWith("network.")||op=="ram.boost"||op==DebuggingDisablePolicy.OP)toolPool else pool}
        val task=try{executor.submit<String>{socket.use{exchange(it,op,args,sendBy,end)}}}catch(e:Exception){socket.close();throw e}
        try{return task.get(timeout,TimeUnit.MILLISECONDS)}
        catch(e:ExecutionException){throw (e.cause?:e)}
        catch(e:TimeoutException){task.cancel(true);throw SocketTimeoutException("Daemon request deadline; outcome may be uncertain")}
        catch(e:InterruptedException){task.cancel(true);Thread.currentThread().interrupt();throw e}
        finally{try{socket.close()}catch(_:Exception){}}
    }
    private fun exchange(s:Socket,op:String,args:JSONObject,sendBy:Long,end:Long):String {
        check(SystemClock.elapsedRealtime()<sendBy&&!Thread.currentThread().isInterrupted){"Daemon connection deadline"}
        val key=DaemonKey.read(context)
        try {
            val request=JSONObject().put("version",DaemonWire.VERSION).put("op",op)
                .put("apk",context.applicationInfo.sourceDir).put("args",args).toString().toByteArray(Charsets.UTF_8)
            require(request.size in 1..DaemonWire.MAX_REQUEST)
            val left=sendBy-SystemClock.elapsedRealtime()
            check(left>0){"Daemon connection deadline"}
            s.connect(InetSocketAddress(InetAddress.getByAddress(byteArrayOf(127,0,0,1)),DaemonWire.PORT),left.toInt())
            s.tcpNoDelay=true
            check(s.inetAddress.isLoopbackAddress){"Unexpected daemon address"}
            val cn=DaemonWire.random()
            DaemonSocketIO.write(s,cn)
            val sn=DaemonSocketIO.read(s,DaemonWire.NONCE,sendBy)
            val proof=DaemonSocketIO.read(s,DaemonWire.NONCE,sendBy)
            check(DaemonWire.equal(proof,DaemonWire.tag(key,"server-proof",sn,cn))){"Daemon authentication failed"}
            val sealed=DaemonWire.seal(key,"request",sn,cn,request)
            check(SystemClock.elapsedRealtime()<sendBy&&!Thread.currentThread().isInterrupted){"Daemon connection deadline"}
            DaemonSocketIO.write(s,DaemonWire.header(sealed.size,DaemonWire.MAX_REQUEST+DaemonWire.GCM_TAG_BYTES),sealed)
            val encrypted=DaemonSocketIO.frame(s,DaemonWire.MAX_REPLY+DaemonWire.GCM_TAG_BYTES,end)
            val reply=DaemonWire.open(key,"response",sn,cn,encrypted)
            val json=JSONObject(String(reply,Charsets.UTF_8))
            check(json.getInt("version")==DaemonWire.VERSION){"Daemon version mismatch"}
            if(!json.getBoolean("ok")){
                if(json.optString("code")==DaemonContinuityPolicy.REQUIRED)throw UpdateRequired()
                error(json.optString("error","Daemon request failed"))
            }
            return json.getString("value")
        }finally{key.fill(0)}
    }
    private fun verifiedStatus(value:String)=JSONObject(value).also{
        check(it.getInt("uid")==2000&&it.getInt("protocol")==DaemonWire.VERSION){"Daemon identity mismatch"}
    }
    fun status(timeoutMs:Long?=null)=verifiedStatus(call("status",timeoutOverrideMs=timeoutMs))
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
    override fun recordingDetail(id:String,from:Int,until:Int)=client.call("fps.detail",JSONObject().put("id",id).put("from",from).put("until",until))
    override fun acknowledgeRecordingDetail(id:String,until:Int){client.call("fps.ack",JSONObject().put("id",id).put("until",until))}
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
