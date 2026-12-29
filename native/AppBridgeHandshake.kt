package com.qtools.originos

import android.content.Context
import android.content.pm.PackageManager
import android.os.Binder
import android.os.Bundle
import android.os.IBinder
import android.os.Parcel
import android.os.Process
import moe.shizuku.server.IShizukuApplication
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Experimental API v13 client handshake. Authorization is session-only. The
 * backend supports explicitly approved shell processes and Binder forwarding. UserService is not yet implemented.
 */
internal class AppBridgeHandshake(private val shell:Context, private val managerPackage:String) {
    private val pm=shell.packageManager
    private val endpoints=ConcurrentHashMap<String,Endpoint>()
    @Volatile private var closed=false
    private val deliveryWorkers=Executors.newFixedThreadPool(2){r->Thread(r,"qtools-bridge-delivery").apply{isDaemon=true}}
    private val processSlots=AtomicInteger(0)
    private val observerEvents=Executors.newSingleThreadExecutor{r->Thread(r,"qtools-bridge-observer").apply{isDaemon=true}}
    private val queuedUids=ConcurrentHashMap.newKeySet<Int>()
    private val pendingStarts=ConcurrentHashMap<Int,Int>()
    private val events=ArrayDeque<JSONObject>()
    private val startedAt=android.os.SystemClock.elapsedRealtime()
    private var nextHealthCheck=0L
    private val reconnectTimer=ScheduledThreadPoolExecutor(1){r->Thread(r,"qtools-bridge-reconnect").apply{isDaemon=true}}.apply{removeOnCancelPolicy=true}
    private val observer:AppBridgeProcessObserver?
    init{
        noManager();ownerActive()
        observer=AppBridgeProcessObserver.open(::processStarted)
        reconnectTimer.scheduleWithFixedDelay({runCatching{reconnect()}},1,1,TimeUnit.SECONDS)
    }
    private fun processStarted(uid:Int,pid:Int){
        if(closed||uid !in 10000..99999||endpoints.values.none{it.identity.uid==uid})return
        pendingStarts.merge(uid,pid){old,new->if(new>0)new else old}
        drainStarts(uid)
    }
    private fun drainStarts(uid:Int){
        if(closed||!queuedUids.add(uid))return
        try{observerEvents.execute{
            try{
                val pid=pendingStarts.remove(uid)?:return@execute
                if(closed)return@execute
                endpoints.values.filter{it.identity.uid==uid}.forEach{endpoint->
                    if(endpoint.observeStart(pid))queueDelivery(endpoint,newProcess=true)
                }
            }finally{
                queuedUids.remove(uid)
                if(pendingStarts.containsKey(uid))drainStarts(uid)
            }
        }}catch(_:Exception){queuedUids.remove(uid);pendingStarts.remove(uid)}
    }
    private fun event(pkg:String,message:String){synchronized(events){if(events.size>=50)events.removeFirst();events.addLast(JSONObject().put("packageName",pkg).put("time",System.currentTimeMillis()).put("message",message.take(160)))}}


    private data class Client(val id:String,val pid:Int,val callback:IShizukuApplication,val death:IBinder.DeathRecipient,
                              var allowed:Boolean=false,var pending:Int?=null,val processes:MutableSet<AppBridgeRemoteProcess> = ConcurrentHashMap.newKeySet())
    private fun noManager(){
        check(!closed&&Process.myUid()==2000){"Bridge unavailable"}
        try{pm.getPackageInfo(AppBridgePolicy.MANAGER,0);error("Official Shizuku is installed; stop the experiment and use the official manager")}
        catch(_:PackageManager.NameNotFoundException){}
    }
    private fun ownerActive(){
        val user=runCatching{
            Class.forName("android.app.ActivityManager").getDeclaredMethod("getCurrentUser").invoke(null) as Int
        }.getOrElse{DumpRunner(2000,256).use{it.run(listOf("/system/bin/am","get-current-user"))}.trim().toIntOrNull()?:-1}
        check(user==0){"Android owner profile must be active"}
    }
    @Suppress("DEPRECATION")
    private fun identity(pkg:String):AppBridgeConsentIdentity {
        noManager()
        require(pkg!=managerPackage&&pkg!=AppBridgePolicy.MANAGER&&pkg.length in 3..255)
        val info=pm.getPackageInfo(pkg,PackageManager.GET_PERMISSIONS or PackageManager.GET_PROVIDERS or PackageManager.GET_SIGNING_CERTIFICATES)
        val app=checkNotNull(info.applicationInfo)
        val uid=app.uid
        val providers=info.providers.orEmpty().filter{AppBridgePolicy.matchesAuthority(it.authority,pkg)}
        val eligible=providers.size==1&&providers.single().let{it.enabled&&it.exported&&it.readPermission==AppBridgePolicy.PROVIDER_PERMISSION&&it.writePermission==AppBridgePolicy.PROVIDER_PERMISSION}
        check(AppBridgePolicy.classify(info.requestedPermissions?.contains(AppBridgePolicy.CLIENT_PERMISSION)==true,providers.isNotEmpty(),eligible,app.enabled,uid in 10000..99999,pm.getPackagesForUid(uid)?.toSet()==setOf(pkg))=="candidate"){"Client identity or provider unsupported"}
        return AppBridgeConsentIdentity.from(info)
    }
    private fun endpointFor(id:AppBridgeConsentIdentity):Endpoint{
        val existing=endpoints[id.pkg]
        if(existing!=null){
            if(existing.identity==id&&existing.checkIdentity())return existing
            existing.close();endpoints.remove(id.pkg,existing)
        }
        if(endpoints.size>=16)endpoints.values.forEach{if(it.canForget()){it.close();endpoints.remove(it.identity.pkg,it)}}
        check(endpoints.size<16){"Too many selected applications; revoke unused clients or restart Bridge"}
        return Endpoint(id).also{endpoints[id.pkg]=it}
    }
    fun deliver(pkg:String):String{
        ownerActive()
        val id=identity(pkg)
        val endpoint=endpointFor(id)
        endpoint.select()
        queueDelivery(endpoint,manual=true)
        return "Connection requested"
    }
    /** Only the authenticated owner control request can create app-level consent. */
    fun authorize(value:String):String{
        ownerActive()
        val (pkg,confirmed)=AppBridgeConsentPolicy.parse(value)
        val id=identity(pkg)
        check(AppBridgeConsentPolicy.matches(id.token(),confirmed)){"App changed since confirmation; reopen its details and approve again"}
        val endpoint=endpointFor(id)
        endpoint.authorize(confirmed)
        queueDelivery(endpoint,manual=true)
        return "App authorized; connecting"
    }
    private fun queueDelivery(endpoint:Endpoint,manual:Boolean=false,newProcess:Boolean=false){
        val attempt=endpoint.beginDelivery(manual,newProcess)?:return
        try{deliveryWorkers.execute{
            try{
                if(!endpoint.canDeliver(attempt))return@execute
                ownerActive()
                if(!endpoint.checkIdentity()||!endpoint.canDeliver(attempt))return@execute
                AppBridgeProviderDelivery.send(shell,endpoint.identity.pkg,endpoint.identity.uid,endpoint)
                event(endpoint.identity.pkg,if(endpoint.hasClient())"Binder delivery confirmed; client attached" else "Provider responded; awaiting client attach")
            }catch(e:Exception){
                event(endpoint.identity.pkg,"Binder delivery failed: "+(e.message?:"unavailable").take(100))
            }finally{if(endpoint.finishDelivery(attempt))queueDelivery(endpoint,manual=true)}
        }}catch(e:Exception){endpoint.finishDelivery(attempt);throw e}
    }
    private fun reconnect(){
        if(closed||endpoints.isEmpty())return
        val now=android.os.SystemClock.elapsedRealtime()
        if(now>=nextHealthCheck){
            nextHealthCheck=now+5000L
            if(runCatching{noManager();ownerActive()}.isFailure){close();return}
            endpoints.values.forEach{if(!it.checkIdentity())endpoints.remove(it.identity.pkg,it)}
        }
        val waiting=endpoints.values.filter{it.shouldReconnect()}
        if(waiting.isEmpty())return
        // Retry only explicitly selected apps that are already running.
        val running=DumpRunner(1200,262144).use{it.run(listOf("/system/bin/ps","-A","-o","UID,PID,NAME"))}
            .lineSequence().map{it.trim()}.toSet()
        for(endpoint in waiting){
            if(running.any{AppBridgeReconnectPolicy.matches(endpoint.identity.uid,it)}){
                queueDelivery(endpoint)
            }
        }
    }
    fun status():String {
        noManager()
        val out=JSONArray()
        endpoints.values.sortedBy{it.identity.pkg}.forEach{endpoint->
            endpoint.rows().forEach{out.put(it)}
        }
        return JSONObject().put("active",true).put("uptimeMs",android.os.SystemClock.elapsedRealtime()-startedAt).put("mode","shell_v13").put("observer",observer?.mode?:"scan_fallback").put("sessions",out).put("events",synchronized(events){JSONArray(events.toList())}).toString()
    }
    fun clearEvents():String {noManager();synchronized(events){events.clear()};return "Logs cleared"}
    fun decision(id:String,allow:Boolean):String {
        noManager();ownerActive()
        for(endpoint in endpoints.values)if(endpoint.decide(id,allow))return if(allow)"Shell access granted" else "Access denied or revoked"
        error("Session expired; refresh and reconnect")
    }
    @Synchronized fun close(){
        if(closed)return
        closed=true
        endpoints.values.forEach{it.close()}
        endpoints.clear()
        observer?.close()
        observerEvents.shutdownNow()
        queuedUids.clear();pendingStarts.clear()
        reconnectTimer.shutdownNow()
        deliveryWorkers.shutdownNow()
    }
    private inner class Endpoint(val identity:AppBridgeConsentIdentity):Binder(){
        private val gate=Any()
        private val clients=HashMap<Int,Client>()
        private val endpointId=UUID.randomUUID().toString()
        private var packageAllowed=false
        private var invalidated=false
        private var reconnectEnabled=true
        private var generation=0L
        private var delivering=false
        private var manualRequested=false
        private var nextAttempt=0L
        private var retryCount=0
        private var lastObservedPid=-1
        fun select()=synchronized(gate){check(!closed&&!invalidated){"Client unavailable"};reconnectEnabled=true;nextAttempt=0;retryCount=0}
        fun authorize(confirmed:String)=synchronized(gate){
            check(!closed&&!invalidated&&checkIdentity()&&AppBridgeConsentPolicy.matches(identity.token(),confirmed)){"Client changed; approve again"}
            setPermission(true)
        }
        private fun pruneDead(){clients.toMap().forEach{(pid,c)->if(!c.callback.asBinder().isBinderAlive)remove(pid,c,"callback dead")}}
        fun hasClient():Boolean=synchronized(gate){pruneDead();clients.isNotEmpty()}
        fun canForget():Boolean=synchronized(gate){pruneDead();!reconnectEnabled&&!packageAllowed&&!delivering&&clients.isEmpty()}
        fun shouldReconnect():Boolean=synchronized(gate){
            pruneDead()
            AppBridgeReconnectPolicy.eligible(reconnectEnabled,invalidated,closed,delivering,clients.isNotEmpty(),android.os.SystemClock.elapsedRealtime(),nextAttempt)
        }
        fun observeStart(pid:Int):Boolean=synchronized(gate){
            pruneDead()
            val fresh=pid>0&&pid!=lastObservedPid
            if(pid>0)lastObservedPid=pid
            AppBridgeReconnectPolicy.eligible(reconnectEnabled,invalidated,closed,delivering,clients.isNotEmpty(),android.os.SystemClock.elapsedRealtime(),nextAttempt,newProcess=fresh)
        }
        fun beginDelivery(manual:Boolean,newProcess:Boolean):Long?=synchronized(gate){
            pruneDead()
            if(manual&&delivering&&!closed&&!invalidated&&reconnectEnabled){manualRequested=true;return@synchronized null}
            if(!AppBridgeReconnectPolicy.eligible(reconnectEnabled,invalidated,closed,delivering,clients.isNotEmpty(),android.os.SystemClock.elapsedRealtime(),nextAttempt,manual,newProcess))return@synchronized null
            delivering=true;generation
        }
        fun canDeliver(attempt:Long):Boolean=synchronized(gate){!closed&&!invalidated&&reconnectEnabled&&generation==attempt}
        fun finishDelivery(attempt:Long):Boolean=synchronized(gate){
            delivering=false
            if(generation==attempt){
                // Start fast; cap retries to avoid spinning on an incompatible provider.
                val delay=if(clients.isNotEmpty())0L else AppBridgeReconnectPolicy.delay(retryCount)
                nextAttempt=android.os.SystemClock.elapsedRealtime()+delay
                retryCount=(retryCount+1).coerceAtMost(3)
            }
            val retry=manualRequested&&!closed&&!invalidated&&reconnectEnabled&&clients.isEmpty()
            manualRequested=false
            retry
        }
        init{attachInterface(null,DESCRIPTOR)}
        fun checkIdentity():Boolean=synchronized(gate){
            if(invalidated)return@synchronized false
            if(runCatching{this@AppBridgeHandshake.identity(identity.pkg)==identity}.getOrDefault(false))true
            else{close();event(identity.pkg,"Client installation changed; access revoked");false}
        }
        private fun verify(){
            check(!closed&&!invalidated&&Binder.getCallingUid()==identity.uid&&Binder.getCallingPid()>0){"Unexpected client caller"}
            check(checkIdentity()){"Client installation changed"}
        }
        private fun client():Client {
            verify()
            return checkNotNull(clients[Binder.getCallingPid()]){"Attach application first"}.also{check(it.callback.asBinder().isBinderAlive){"Client disconnected"}}
        }
        private fun permit():Client=client().also{check(it.allowed){"User authorization required"};ownerActive()}
        private fun replyPermission(c:Client,request:Int,allowed:Boolean){
            c.callback.dispatchRequestPermissionResult(request,Bundle().apply{putBoolean("shizuku:request-permission-reply-allowed",allowed);putBoolean("shizuku:request-permission-reply-is-onetime",true)})
        }
        private fun attach(data:Parcel){
            verify()
            val callback=IShizukuApplication.Stub.asInterface(data.readStrongBinder())?:error("Missing callback")
            check(data.readInt()==1){"Missing application arguments"}
            val args=Bundle.CREATOR.createFromParcel(data)
            check(args.getString("shizuku:attach-package-name")==identity.pkg&&args.getInt("shizuku:attach-api-version")==13){"Unsupported client API"}
            check(data.dataAvail()==0){"Unexpected application arguments"}
            val pid=Binder.getCallingPid()
            val old=clients[pid]
            if(old!=null&&old.callback.asBinder()==callback.asBinder()){
                notifyAttach(old);return
            }
            check(clients.size<8||old!=null){"Too many client processes"}
            old?.let{remove(pid,it)}
            val id=UUID.randomUUID().toString()
            val death=IBinder.DeathRecipient{synchronized(gate){clients[pid]?.takeIf{it.id==id}?.let{remove(pid,it,"Binder death")}}}
            val c=Client(id,pid,callback,death,allowed=packageAllowed)
            callback.asBinder().linkToDeath(death,0)
            clients[pid]=c;retryCount=0;nextAttempt=0;event(identity.pkg,"Client attached (PID "+pid+", "+(if(c.allowed)"authorized)" else "permission needed)"))
            try{notifyAttach(c)}catch(e:Exception){remove(pid,c);throw e}
        }
        private fun notifyAttach(c:Client){
            c.callback.bindApplication(Bundle().apply{
                putInt("shizuku:attach-reply-version",13);putInt("shizuku:attach-reply-patch-version",0)
                putInt("shizuku:attach-reply-uid",2000);putString("shizuku:attach-reply-secontext","u:r:shell:s0")
                putBoolean("shizuku:attach-reply-permission-granted",c.allowed)
                putBoolean("shizuku:attach-reply-should-show-request-permission-rationale",false)
            })
        }
        private fun remove(pid:Int,c:Client,reason:String="session replaced"){
            clients.remove(pid);c.allowed=false;c.pending=null
            if(clients.isEmpty()){nextAttempt=0;retryCount=0;lastObservedPid=-1}
            c.processes.toList().forEach{it.stop()};event(identity.pkg,"Client disconnected (PID "+pid+", "+reason+")")
            runCatching{c.callback.asBinder().unlinkToDeath(c.death,0)}
        }
        fun close()=synchronized(gate){invalidated=true;reconnectEnabled=false;manualRequested=false;generation++;packageAllowed=false;clients.toMap().forEach{(pid,c)->remove(pid,c,"Bridge stopped")}}
        fun rows():List<JSONObject> = synchronized(gate){
            if(!checkIdentity())return@synchronized emptyList()
            pruneDead()
            if(clients.isEmpty())listOf(JSONObject().put("packageName",identity.pkg).put("id",endpointId).put("grantId",endpointId).put("authorized",packageAllowed).put("delivering",delivering).put("state",if(packageAllowed)"authorized_disconnected" else if(!reconnectEnabled)"revoked" else if(delivering)"connecting" else "awaiting_attach"))
            else clients.values.sortedBy{it.pid}.map{c->JSONObject().put("packageName",identity.pkg).put("pid",c.pid)
                .put("id",c.id).put("grantId",endpointId).put("authorized",packageAllowed).put("delivering",delivering).put("state",if(c.allowed)"allowed" else if(c.pending!=null)"pending" else if(!reconnectEnabled)"revoked" else "attached")}
        }
        fun decide(id:String,allow:Boolean):Boolean=synchronized(gate){
            val c=clients.values.firstOrNull{it.id==id}
            if(c==null&&(id!=endpointId||allow))return@synchronized false
            check(checkIdentity()){"Client changed"}
            if(allow)check(c!=null&&c.callback.asBinder().isBinderAlive&&c.pending!=null){"Client must explicitly request permission"}
            setPermission(allow)
            true
        }
        private fun setPermission(allow:Boolean){
            packageAllowed=allow
            reconnectEnabled=allow;generation++;nextAttempt=0;retryCount=0
            if(!allow)manualRequested=false
            clients.values.toList().forEach{entry->
                entry.allowed=allow
                val request=entry.pending;entry.pending=null
                if(!allow)entry.processes.toList().forEach{it.stop()}
                // SDK caches permissionGranted in bindApplication; a permission
                // result callback alone does not reliably refresh that cache.
                runCatching{notifyAttach(entry)}
                if(request!=null)runCatching{replyPermission(entry,request,allow)}
            }
            event(identity.pkg,if(allow)"Shell access approved for this app installation" else "Shell access revoked or denied")
        }
        private fun startRemote(c:Client,request:AppBridgeExecutionPolicy.Request):AppBridgeRemoteProcess {
            check(c.processes.size<3){"Client process limit reached"}
            val n=processSlots.incrementAndGet()
            if(n>8){processSlots.decrementAndGet();error("Bridge process limit reached")}
            val remote=try{
                AppBridgeRemoteProcess.launch(request,identity.uid,c.pid,
                    authorize={synchronized(gate){check(permit()===c){"Process authorization changed"}}},
                    onClosed={p->c.processes.remove(p);processSlots.decrementAndGet()})
            }catch(e:Exception){processSlots.decrementAndGet();throw e}
            c.processes.add(remote)
            try{remote.startPumps()}catch(e:Exception){remote.stop();throw e}
            event(identity.pkg,"Remote process started")
            return remote
        }
        override fun onTransact(code:Int,data:Parcel,reply:Parcel?,flags:Int):Boolean {
            if(code==IBinder.INTERFACE_TRANSACTION)return super.onTransact(code,data,reply,flags)
            data.enforceInterface(DESCRIPTOR)
            val out=checkNotNull(reply){"Synchronous request required"}
            if(code==1){
                        synchronized(gate){permit()}
                        val target=checkNotNull(data.readStrongBinder()){"Missing remote Binder"}
                        check(target !is Binder&&target.isBinderAlive){"Invalid remote Binder target"}
                        val targetCode=data.readInt();val targetFlags=data.readInt()
                        require(targetCode in IBinder.FIRST_CALL_TRANSACTION..IBinder.LAST_CALL_TRANSACTION&&targetFlags in setOf(0,IBinder.FLAG_ONEWAY)&&data.dataAvail() in 0..262144){"Invalid Binder transaction"}
                        val payload=Parcel.obtain()
                        val token=Binder.clearCallingIdentity()
                        try{
                            payload.appendFrom(data,data.dataPosition(),data.dataAvail());payload.setDataPosition(0)
                            check(target.transact(targetCode,payload,out,targetFlags)){"Remote Binder transaction not handled"}
                            event(identity.pkg,"Remote Binder transaction completed")
                        }finally{Binder.restoreCallingIdentity(token);payload.recycle()}
                return true
            }
            synchronized(gate){
                when(code){
                    18->{attach(data);out.writeNoException()}
                    3->{client();out.writeNoException();out.writeInt(13)}
                    4->{client();out.writeNoException();out.writeInt(2000)}
                    5->{permit();val permission=data.readString()?:error("Missing permission");out.writeNoException();out.writeInt(pm.checkPermission(permission,"com.android.shell"))}
                    9->{client();out.writeNoException();out.writeString("u:r:shell:s0")}
                    15->{
                        val c=client();val request=data.readInt()
                        if(c.allowed){ownerActive();replyPermission(c,request,true)}
                        else if(c.pending==null){c.pending=request;event(identity.pkg,"Permission requested (PID "+c.pid+")")}
                        else if(c.pending!=request)replyPermission(c,request,false)
                        out.writeNoException()
                    }
                    16->{val c=client();out.writeNoException();out.writeInt(if(c.allowed)1 else 0)}
                    17->{client();out.writeNoException();out.writeInt(0)}
                    8->{
                        val c=permit()
                        val command=data.createStringArray()?:error("Missing command")
                        val env=data.createStringArray()
                        val dir=data.readString()
                        check(data.dataAvail()==0){"Unexpected process arguments"}
                        val request=AppBridgeExecutionPolicy.parse(command.toList(),env?.toList(),dir)
                        val token=Binder.clearCallingIdentity()
                        try{
                            val remote=startRemote(c,request)
                            out.writeNoException();out.writeStrongBinder(remote.asBinder())
                        }finally{Binder.restoreCallingIdentity(token)}
                    }
                    10->{
                        permit()
                        val key=data.readString()?:error("Missing property")
                        val fallback=data.readString().orEmpty()
                        require(key.matches(Regex("[A-Za-z0-9_.-]{1,128}"))&&fallback.length<=4096)
                        val token=Binder.clearCallingIdentity()
                        try{val value=DumpRunner(2000,4096).use{it.run(listOf("/system/bin/getprop",key))}.trimEnd();out.writeNoException();out.writeString(value.ifEmpty{fallback})}
                        finally{Binder.restoreCallingIdentity(token)}
                    }
                    11->{
                        permit()
                        val key=data.readString()?:error("Missing property")
                        val value=data.readString()?:error("Missing property value")
                        require(key.matches(Regex("[A-Za-z0-9_.-]{1,128}"))&&value.length<=4096&&'\u0000' !in value)
                        val token=Binder.clearCallingIdentity()
                        try{DumpRunner(2000,4096).use{it.run(listOf("/system/bin/setprop",key,value))};out.writeNoException()}
                        finally{Binder.restoreCallingIdentity(token)}
                    }
                    else->{event(identity.pkg,"Unsupported API transaction "+code);throw SecurityException("Operation not supported by QTools App Bridge")}
                }
            }
            return true
        }
    }
    companion object {private const val DESCRIPTOR="moe.shizuku.server.IShizukuService"}
}
