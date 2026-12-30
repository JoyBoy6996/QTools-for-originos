package com.qtools.originos

import java.net.ServerSocket
import java.net.Socket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.RejectedExecutionException
import android.os.Process
import android.os.SystemClock
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/** Starts only after explicit owner-authorized ADB activation. */
object QToolsDaemonMain {
    @JvmStatic fun main(args:Array<String>) {
        if(Process.myUid()!=2000){Log.e("QToolsDaemon","Shell UID required");kotlin.system.exitProcess(1)}
        try {
            val apk=System.getenv("QTOOLS_DAEMON_APK")?:error("Missing APK path")
            val inherited=if(args.contentEquals(arrayOf(DaemonContinuityPolicy.MODE)))DaemonContinuity.receive(apk) else null
            val key=inherited?.key?:if(args.contentEquals(arrayOf("--key-stdin")))
                java.io.FileInputStream(java.io.FileDescriptor.`in`).use{DaemonActivationPolicy.readKey(it)}
            else {
                require(args.isEmpty()){"Unknown activation mode"}
                DaemonWire.key(System.getenv("QTOOLS_DAEMON_TOKEN")?:error("Missing activation credential"))
            }
            try{
                val installed=DaemonContinuity.installed()
                check(installed.apk==apk&&(inherited==null||installed.uid==inherited.uid)){"Installed APK mismatch"}
                // APK verification is performed once at initial activation, never on normal tool requests.
                // If this firmware cannot verify it, normal activation still works; continuity fails closed.
                val signers=inherited?.signers?:runCatching{DaemonContinuity.signers(apk)}.getOrElse{
                    Log.w("QToolsDaemon","Automatic update continuity unavailable");null
                }
                check(DaemonContinuity.installed()==installed){"Installed QTools changed during activation"}
                DaemonServer(key,installed.uid,apk,signers).run()
            }finally{key.fill(0);inherited?.erase()}
        }catch(e:Exception){Log.e("QToolsDaemon","Startup/exit: "+e.javaClass.simpleName+": "+(e.message?:"unavailable").take(200));kotlin.system.exitProcess(1)}
        kotlin.system.exitProcess(0)
    }
}

private class DaemonServer(private val key:ByteArray,private val owner:Int,private val apk:String,private val pinnedSigners:String?) {
    private val started=SystemClock.elapsedRealtime()
    private val timers=ScheduledThreadPoolExecutor(1).apply{removeOnCancelPolicy=true}
    // Short unauthenticated handshakes run outside the operation lock; bound both
    // concurrent connections and queued work. Closing deadlines also bound writes.
    private val connections=ThreadPoolExecutor(0,16,20,TimeUnit.SECONDS,SynchronousQueue<Runnable>())
    // Keep connection capacity for heartbeats even when authenticated tool work is slow.
    private val bulkSlots=java.util.concurrent.Semaphore(8)
    private val lock=Any()
    private val exclusiveWork=DaemonExclusiveWork(lock)
    private var fileBusy=false // guarded by lock; prevents file/stop/handover races
    private val ioTimers=ScheduledThreadPoolExecutor(1).apply{removeOnCancelPolicy=true}
    private var lease:ScheduledFuture<*>?=null
    private var expiry:ScheduledFuture<*>?=null
    private var fps:QToolsService?=null
    private var hardware:HardwareService?=null
    private val hardwareLane=PerformanceSingleFlight()
    private val cpuAppsLane=PerformanceSingleFlight()
    private val tweaksLane=PerformanceSingleFlight()
    private val coreSync=CoreSyncRuntime(owner,"Domain")
    private val shellLane=PerformanceSingleFlight()
    private val shellEngine=ShellEngine()
    private val ramReadBusy=java.util.concurrent.atomic.AtomicBoolean(false)
    private var compiler:AppCompilerEngine?=null
    private fun compiler()=compiler?:AppCompilerEngine().also{compiler=it}
    private var game:GameModeEngine?=null
    private var frame:FrameEngineController?=null
    private val packageContext=DaemonPackageContext(owner,apk)
    private var packageEngine:PackageService?=null
    private var databaseUpload:DaemonDatabaseUpload?=null
    private val fileEngine=DaemonFiles(stopApp={ pkg ->
        exclusive {
            check(!monitoring){"Stop FPS monitoring before app data backup or restore"}
            val service=packageService()
            val info=JSONObject(service.inspect(pkg,0))
            val risk=info.getString("risk")
            require(info.getBoolean("installed")&&!info.getBoolean("system")&&risk in setOf("Recommended","Unclassified")){"App data archive is restricted to eligible third-party apps"}
            val stopped=JSONObject(service.change(pkg,0,"forceStop",risk))
            check(stopped.optBoolean("ok")){stopped.optString("message","Could not stop app")}
        }
    })
    private var monitoring=false
    private var monitorId=""
    @Volatile private var stopping=false
    private var leaseGeneration=0L
    private var expiryGeneration=0L
    private var replacement:DaemonContinuity.Candidate?=null
    fun run(){
        try{
            ServerSocket().use{server->
                server.reuseAddress=true
                server.bind(InetSocketAddress(InetAddress.getByAddress(byteArrayOf(127,0,0,1)),DaemonWire.PORT),8)
                synchronized(lock){renewExpiry()}
                Log.i("QToolsDaemon","Encrypted loopback listener ready; protocol "+DaemonWire.VERSION+"; owner UID "+owner)
                // Only the authenticated STOP or validated handover handler
                // closes the listener after attempting its reply.
                while(true){
                    val s=server.accept()
                    if(stopping){s.close();continue}
                    try{connections.execute{
                        try{s.use{handle(it){server.close()}}}catch(_:Exception){}
                    }}catch(_:RejectedExecutionException){try{s.close()}catch(_:Exception){}}
                }
            }
        }catch(e:java.net.SocketException){if(!stopping)throw e}
        finally{
            synchronized(lock){stopping=true}
            connections.shutdown()
            try{if(!connections.awaitTermination(4,TimeUnit.SECONDS))connections.shutdownNow()}
            catch(_:InterruptedException){connections.shutdownNow();Thread.currentThread().interrupt()}
            synchronized(lock){cleanup()}
            timers.shutdownNow();ioTimers.shutdownNow()
            // The candidate is inert until the old listener and engines have closed.
            replacement?.let{candidate->
                try{candidate.commit()}
                catch(e:Exception){candidate.close();Log.e("QToolsDaemon","Updated Domain could not be committed")}
            }
        }
    }
    private fun renewExpiry(){
        val generation=++expiryGeneration
        expiry?.cancel(false)
        expiry=timers.schedule({
            synchronized(lock){if(!stopping&&generation==expiryGeneration){cleanup();kotlin.system.exitProcess(0)}}
        },24,TimeUnit.HOURS)
    }
    private fun renewMonitor(){
        val generation=++leaseGeneration
        lease?.cancel(false)
        if(monitoring)lease=timers.schedule({
            synchronized(lock){
                if(monitoring&&generation==leaseGeneration){
                    try{fps?.stopMonitoring()}catch(_:Exception){}
                    monitoring=false
                }
            }
        },15,TimeUnit.SECONDS)
    }
    private fun cleanup(){
        stopping=true;lease?.cancel(false);expiry?.cancel(false)
        try{fps?.closeForDaemon()}catch(_:Exception){}
        try{hardware?.closeForDaemon()}catch(_:Exception){}
        try{shellEngine.close()}catch(_:Exception){}
        try{coreSync.close()}catch(_:Exception){}
        try{compiler?.close()}catch(_:Exception){}
        try{game?.close()}catch(_:Exception){}
        try{frame?.close()}catch(_:Exception){}
        try{packageEngine?.closeForDaemon()}catch(_:Exception){}
        try{packageContext.close()}catch(_:Exception){}
        databaseUpload=null
        try{fileEngine.close()}catch(_:Exception){}
        monitoring=false
    }
    // Reserve incompatible operations under the short control lock, then do I/O
    // without holding it. The reservation is also checked by stop/handover/start.
    private fun <T> exclusive(validate:()->Unit={}, action:()->T):T=
        exclusiveWork.run({
            validate()
            check(!stopping&&!monitoring){"Stop FPS monitoring or wait for the active tool"}
        },action)
    private fun isControl(op:String)=op=="frame.heartbeat"||op=="status"||op=="stop"||
        op in setOf("fps.snapshot","fps.stop","fps.record","fps.recordStop","fps.detail","fps.ack","fps.segments")
    private fun handle(s:Socket,closeListener:()->Unit){
        if(!s.inetAddress.isLoopbackAddress)return
        s.tcpNoDelay=true
        val handshake=ioTimers.schedule({try{s.close()}catch(_:Exception){}},3,TimeUnit.SECONDS)
        val cn:ByteArray
        val sn=DaemonWire.random()
        val raw:ByteArray
        try{
            val end=DaemonSocketIO.deadline(3000)
            cn=DaemonSocketIO.read(s,DaemonWire.NONCE,end)
            DaemonSocketIO.write(s,sn,DaemonWire.tag(key,"server-proof",sn,cn))
            val encrypted=DaemonSocketIO.frame(s,DaemonWire.MAX_REQUEST+DaemonWire.GCM_TAG_BYTES,end)
            raw=DaemonWire.open(key,"request",sn,cn,encrypted)
        }finally{handshake.cancel(false)}
        val envelope=JSONObject().put("version",DaemonWire.VERSION)
        val authenticatedAt=SystemClock.elapsedRealtime()
        var stopAfterReply=false
        var bulkAcquired=false
        try{
            try{
                val request=JSONObject(String(raw,Charsets.UTF_8))
                val op=request.getString("op")
                require(request.getInt("version")==DaemonWire.VERSION&&op in DaemonWire.operations){"Unsupported protocol or operation"}
                if(!isControl(op)){
                    check(bulkSlots.tryAcquire()){"Daemon busy; retry tool request"}
                    bulkAcquired=true
                }
                fun validate(){
                    check(!stopping&&!s.isClosed){"Daemon stopping or connection expired"}
                    if(op!="stop"&&op!=DaemonContinuityPolicy.OP&&request.getString("apk")!=apk)
                        throw UpdateRequired()
                    if(op==DaemonContinuityPolicy.OP)check(request.getString("apk")!=apk){"Domain already uses this APK"}
                    check(SystemClock.elapsedRealtime()-authenticatedAt<=2000){"Daemon busy; request was not executed"}
                }
                val value=if(op.startsWith("file.")){
                    synchronized(lock){
                        validate();renewExpiry()
                        check(!fileBusy){"File operation already in progress"}
                        fileBusy=true
                    }
                    try{validate();fileEngine.dispatch(op,request.getJSONObject("args"))}
                    finally{synchronized(lock){fileBusy=false}}
                }else if(op.startsWith("package.")||op.startsWith("game.")||op=="ram.boost"||
                    op.startsWith("network.")||op==DebuggingDisablePolicy.OP){
                    exclusive({validate();renewExpiry()}){
                        // No slow package, game, network or RAM command holds lock.
                        if(op=="ram.boost")synchronized(lock){
                            check(!ramReadBusy.get()&&compiler?.busy()!=true){"RAM or ART operation in progress"}
                        }
                        dispatch(op,request.getJSONObject("args"))
                    }
                }else if(op=="hardware"||op=="hardware.batch"){
                    // Capture the service under the authenticated control lock, then release
                    // that lock before probing sysfs. Only one hardware request can run.
                    val service=synchronized(lock){validate();renewExpiry();hardware()}
                    hardwareLane.run {
                        validate()
                        val args=request.getJSONObject("args")
                        if(op=="hardware")service.snapshot(args.getString("group"),args.getBoolean("skipGpu"))
                        else{
                            val groups=args.getJSONArray("groups")
                            require(groups.length() in 1..4)
                            service.snapshotBatch(Array(groups.length()){groups.getString(it)})
                        }
                    }
                }else if(op=="ram.processes"){
                    val args=request.getJSONObject("args")
                    synchronized(lock){
                        validate()
                        require(args.length()==0)
                        check(!monitoring&&!exclusiveWork.busy()){"Stop FPS monitoring or wait for the active tool"}
                        check(compiler?.busy()!=true){"ART job in progress"}
                        check(ramReadBusy.compareAndSet(false,true)){"RAM operation already in progress"}
                        try{renewExpiry()}catch(e:Exception){ramReadBusy.set(false);throw e}
                    }
                    try{RamEngine.processes()}finally{ramReadBusy.set(false)}
                }else if(op in setOf("compiler.capabilities","compiler.inspect")){
                    val service=synchronized(lock){validate();renewExpiry();compiler()}
                    val args=request.getJSONObject("args")
                    validate()
                    if(op=="compiler.capabilities"){require(args.length()==0);service.capabilities()}
                    else{require(args.length()==1);service.inspect(args.getString("pkg"))}
                }else if(op=="cpu.apps"){
                    synchronized(lock){validate();renewExpiry()}
                    require(request.getJSONObject("args").length()==0)
                    cpuAppsLane.run{validate();CpuAppsEngine.read()}
                }else if(op=="tweaks.exchange"){
                    synchronized(lock){validate();renewExpiry()}
                    val args=request.getJSONObject("args");require(args.length()==1)
                    tweaksLane.run{validate();TweaksShell(owner).use{it.exchange(args.getString("raw"))}}
                }else if(op=="coresync.exchange"){
                    synchronized(lock){validate();renewExpiry()}
                    val args=request.getJSONObject("args");require(args.length()==1)
                    tweaksLane.run{validate();coreSync.exchange(args.getString("raw"))}
                }else if(op.startsWith("shell.")){
                    synchronized(lock){validate();renewExpiry()}
                    val args=request.getJSONObject("args")
                    shellLane.run{
                        validate()
                        check(android.os.Process.myUid()==2000){"Owner shell required"}
                        when(op){
                            "shell.identity"->{require(args.length()==0);JSONObject().put("uid",2000).put("provider","daemon").put("recoverable",true).put("jobId",shellEngine.currentId()?:JSONObject.NULL).toString()}
                            "shell.start"->{
                                require(args.length()==2)
                                DumpRunner(1500,4096).use{r->check(r.run(listOf("/system/bin/am","get-current-user")).trim()=="0"){"Android owner profile must be active"}}
                                validate()
                                shellEngine.start(args.getString("command"),args.getString("id"))
                            }
                            "shell.read"->{require(args.length()==2);shellEngine.read(args.getString("id"),args.getLong("after"))}
                            "shell.cancel"->{require(args.length()==1);shellEngine.cancel(args.getString("id"));"Cancelled"}
                            "shell.ack"->{require(args.length()==2);shellEngine.acknowledge(args.getString("id"),args.getLong("cursor"));"Acknowledged"}
                            else->error("Unsupported shell operation")
                        }
                    }
                }else if(op=="battery.usage"){
                    val args=request.getJSONObject("args");require(args.length()==0)
                    synchronized(lock){
                        validate();renewExpiry()
                        check(batteryAccountingBusy.compareAndSet(false,true)){"Battery accounting already running"}
                    }
                    try{BatteryUsageReader.read()}finally{batteryAccountingBusy.set(false)}
                }else synchronized(lock){
                    validate()
                    val result=if(op==DaemonContinuityPolicy.OP){
                        require(request.getJSONObject("args").length()==0)
                        check(!monitoring){"Waiting for the previous FPS monitor lease to end"}
                        check(!exclusiveWork.busy()&&!fileBusy){"Waiting for active tool operations to finish"}
                        check(!batteryAccountingBusy.get()){"Waiting for battery accounting to finish"}
                        check(compiler?.busy()!=true){"Waiting for the ART compilation job to finish"}
                        check(!ramReadBusy.get()){"Waiting for the RAM scan to finish"}
                        // The persistent engine runs hardware, CPU and tweak work outside
                        // the control lock. Hold these non-queuing lanes until commit is set
                        // so an already-running operation cannot overlap the replacement.
                        hardwareLane.run { cpuAppsLane.run { tweaksLane.run { shellLane.run {
                            check(!shellEngine.busy()){"Stop the active shell command before Domain update"}
                            synchronized(fileEngine){
                                fileEngine.requireIdleForHandover()
                                val signing=checkNotNull(pinnedSigners){"Update continuity unavailable; recover Domain"}
                                val candidate=DaemonContinuity.prepare(key,owner,apk,signing,request.getString("apk"))
                                replacement=candidate;stopping=true
                            }
                        } } } }
                        "Handover accepted"
                    }else dispatch(op,request.getJSONObject("args"))
                    stopAfterReply=(op=="stop"||op==DaemonContinuityPolicy.OP)&&stopping
                    if(!stopping)renewExpiry()
                    result
                }
                envelope.put("ok",true).put("value",value)
            }catch(e:Exception){
                if(e is UpdateRequired)envelope.put("code",DaemonContinuityPolicy.REQUIRED)
                envelope.put("ok",false).put("error",(e.message?:e.javaClass.simpleName).take(300))}
            catch(_:LinkageError){envelope.put("ok",false).put("error","Platform API unavailable")}
            var reply=envelope.toString().toByteArray(Charsets.UTF_8)
            if(reply.size>DaemonWire.MAX_REPLY)reply=JSONObject().put("version",DaemonWire.VERSION).put("ok",false).put("error","Response exceeded limit").toString().toByteArray(Charsets.UTF_8)
            val encrypted=DaemonWire.seal(key,"response",sn,cn,reply)
            val deadline=ioTimers.schedule({try{s.close()}catch(_:Exception){}},3,TimeUnit.SECONDS)
            try{DaemonSocketIO.write(s,DaemonWire.header(encrypted.size,DaemonWire.MAX_REPLY+DaemonWire.GCM_TAG_BYTES),encrypted)}
            finally{deadline.cancel(false)}
        }finally{
            if(bulkAcquired)bulkSlots.release()
            if(stopAfterReply)closeListener()
        }
    }
    private class UpdateRequired:IllegalStateException("Installed QTools update requires authenticated Domain handover")
    private fun fps()=fps?:QToolsService().also{fps=it}
    private fun hardware()=hardware?:HardwareService("QTools Daemon").also{hardware=it}
    private fun game()=game?:GameModeEngine(0).also{game=it}
    private fun start(action:()->String):String {
        check(!monitoring&&!exclusiveWork.busy()){"Stop the active monitor or wait for the active tool"}
        check(!ramReadBusy.get()){"RAM process scan in progress; retry monitoring"}
        check(compiler?.busy()!=true){"ART job in progress"}
        val userCheck=DumpRunner(2000,4096)
        try{check(userCheck.run(listOf("/system/bin/am","get-current-user")).trim()=="0"){"Android owner profile must be active"}}finally{userCheck.close()}
        monitoring=true;monitorId=java.util.UUID.randomUUID().toString();renewMonitor()
        return try{JSONObject(action()).put("monitorId",monitorId).toString()}catch(e:Exception){try{fps?.stopMonitoring()}catch(_:Exception){};monitoring=false;monitorId="";renewMonitor();throw e}
    }
    private fun packageService():PackageService{
        check(!monitoring){"Stop FPS monitoring before using App Manager"}
        return packageEngine?:PackageService.forDaemon(packageContext.get()).also{packageEngine=it}
    }
    private fun network(op:String):String{
        check(!monitoring){"Stop FPS monitoring before using Network Lock"}
        val r=DumpRunner(5000,65536)
        try{
            check(r.run(listOf("/system/bin/am","get-current-user")).trim()=="0"){"Android owner profile must be active"}
            when(op){
                "network.grant"->r.run(listOf("/system/bin/pm","grant","--user","0","com.qtools"+".originos","android.permission.WRITE_SECURE_SETTINGS"))
                "network.assist"->{
                    val target=r.run(listOf("/system/bin/settings","--user","0","get","secure","assistant")).trim()
                    check(NetworkLockTargets.launchAllowed(target)){"Expected NetworkState assistant is no longer selected"}
                    r.run(listOf("/system/bin/input","keyevent","KEYCODE_ASSIST"))
                }
                else->error("Unsupported network operation")
            }
            return "Accepted"
        }finally{r.close()}
    }
    private val batteryAccountingBusy=java.util.concurrent.atomic.AtomicBoolean(false)
    private fun dispatch(op:String,a:JSONObject):String=when(op){
        "status"->JSONObject().put("uid",Process.myUid()).put("protocol",DaemonWire.VERSION)
            .put("uptimeMs",SystemClock.elapsedRealtime()-started).put("monitoring",monitoring).put("monitorId",if(monitoring)monitorId else JSONObject.NULL).put("transport","Encrypted loopback").put("continuityEnabled",pinnedSigners!=null)
            .put("capabilities",JSONArray(listOf("FPS","Hardware","Game Mode","App Manager","Network Lock","RAM Monitor","File Manager","Battery Monitor","Frame Engine","System Tweaks","App Compiler"))).toString()
        DebuggingDisablePolicy.OP->{
            require(a.length()==1)
            check(Process.myUid()==2000){"Shell UID required"}
            check(!monitoring){"Stop FPS monitoring before disabling debugging"}
            val target=a.getString("target")
            val results=DumpRunner(3000,4096).use{runner->
                check(runner.run(listOf("/system/bin/am","get-current-user")).trim()=="0"){"Android owner profile required"}
                DebuggingDisablePolicy.execute(target){command->runner.run(command)}
            }
            val rows=JSONArray()
            for(result in results)rows.put(JSONObject()
                .put("key",result.key).put("before",result.before?:JSONObject.NULL)
                .put("after",result.after?:JSONObject.NULL).put("attempted",result.attempted)
                .put("writeError",result.writeError?:JSONObject.NULL)
                .put("readError",result.readError?:JSONObject.NULL))
            JSONObject().put("results",rows).toString()
        }
        "resource"->JSONObject().put("pssMiB",android.os.Debug.getPss().takeIf{it>0}?.let{it/1024.0}?:JSONObject.NULL)
            .put("cpuSeconds",Process.getElapsedCpuTime()/1000.0).toString()
        "compiler.start"->{require(a.length()==3);check(!monitoring&&!ramReadBusy.get()&&!exclusiveWork.busy()){"Stop monitoring and RAM or tool operations first"};compiler().start(a.getString("id"),a.getString("pkg"),a.getString("mode"))}
        "compiler.poll"->{require(a.length()==1);compiler().poll(a.getString("id"))}
        "compiler.cancel"->{require(a.length()==1);compiler().cancel(a.getString("id"))}
        "stop"->{check(!exclusiveWork.busy()&&!fileBusy){"Tool operation in progress"};check(compiler?.busy()!=true){"ART job in progress"};check(!monitoring){"Stop FPS monitoring first"};check(!ramReadBusy.get()){"RAM operation in progress"};stopping=true;"Stopped"}
        "fps.start"->start{fps().startMonitoring(a.getString("pkg"))}
        "fps.auto"->{
            val arr=a.getJSONArray("packages");require(arr.length() in 1..500)
            val packages=Array(arr.length()){arr.getString(it)}
            start{fps().startAutoMonitoring(packages)}
        }
        "fps.system"->start{fps().startSystemMonitoring()}
        "fps.snapshot"->{check(fps!=null){"No monitor session"};renewMonitor();JSONObject(fps().monitorSnapshot()).put("monitorId",if(monitoring)monitorId else JSONObject.NULL).toString()}
        "fps.stop"->{val result=fps().stopMonitoring();monitoring=false;monitorId="";renewMonitor();result}
        "fps.record"->{check(monitoring);val n=a.getInt("minutes");require(n in setOf(0,5,10,15,20));renewMonitor();fps().recordingStart(n)}
        "fps.recordStop"->{check(monitoring);renewMonitor();fps().recordingStop()}
        "fps.detail"->{check(fps!=null){"No recording service"};renewMonitor();fps().recordingDetail(a.getString("id"),a.getInt("from"),a.getInt("until"))}
        "fps.ack"->{check(fps!=null){"No recording service"};fps().acknowledgeRecordingDetail(a.getString("id"),a.getInt("until"));"Acknowledged"}
        "fps.segments"->{val after=a.getInt("after");val before=a.getInt("before");require(after>=-1&&before>=after&&before.toLong()-after<=64);fps().completedSegments(after,before)}
        "fps.layers"->{check(!monitoring);fps().layers()}
        "fps.timeStats"->{check(!monitoring);fps().timeStats(a.getString("pkg"))}
        "frame.heartbeat"->{
            require(a.length()==2)
            val engine=frame?:FrameEngineController(owner).also{frame=it}
            engine.heartbeat(a.getString("config"),a.getBoolean("interactive"))
        }
        "game.inspect"->{check(!monitoring){"Stop FPS monitoring before Game Mode"};game().inspect(a.getString("pkg"))}
        "game.apply"->{check(!monitoring){"Stop FPS monitoring before Game Mode"};game().apply(a.getString("pkg"),a.getString("mode"),a.getInt("fps"),a.getInt("scale"))}
        "game.reset"->{check(!monitoring){"Stop FPS monitoring before Game Mode"};game().reset(a.getString("pkg"))}
        "package.inventory"->packageService().inventory(a.getInt("user"))
        "package.inspect"->packageService().inspect(a.getString("pkg"),a.getInt("user"))
        "package.change"->packageService().change(a.getString("pkg"),a.getInt("user"),a.getString("action"),a.getString("risk"))
        "package.parts"->packageService().apkParts(a.getString("pkg"),a.getInt("user"))
        "package.chunk"->packageService().readApkChunk(a.getString("pkg"),a.getInt("user"),a.getInt("part"),a.getLong("offset"))
        "package.dbState"->packageService().databaseRevision()
        "package.dbBegin"->{packageService();databaseUpload=null;databaseUpload=DaemonDatabaseUpload(a.getString("revision"),a.getInt("size"));"Ready"}
        "package.dbChunk"->{
            check(!monitoring)
            val upload=databaseUpload?:error("No database upload")
            try{upload.append(a.getInt("offset"),android.util.Base64.decode(a.getString("data"),android.util.Base64.NO_WRAP))}
            catch(e:Exception){databaseUpload=null;throw e}
            "Accepted"
        }
        "package.dbCommit"->{val service=packageService();val upload=databaseUpload?:error("No database upload");databaseUpload=null;service.loadRawDatabase(upload.finish(),upload.revision)}
        "ram.boost"->{require(a.length()==0);RamEngine.boost()}
        "network.grant","network.assist"->network(op)
        else->error("Unsupported operation")
    }
}
