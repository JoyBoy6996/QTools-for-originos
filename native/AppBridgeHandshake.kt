package com.qtools.originos

import android.content.Context
import android.content.pm.PackageManager
import android.os.Binder
import android.os.Bundle
import android.os.IBinder
import android.os.Parcel
import android.os.ParcelFileDescriptor
import android.os.Process
import moe.shizuku.server.IShizukuApplication
import moe.shizuku.server.IRemoteProcess
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Experimental API v13 client handshake. Authorization is session-only. The
 * prototype exposes only fixed diagnostics, not general commands or UserService.
 */
internal class AppBridgeHandshake(private val shell:Context, private val managerPackage:String) {
    private val pm=shell.packageManager
    private val endpoints=ConcurrentHashMap<String,Endpoint>()
    @Volatile private var closed=false

    private data class Identity(val pkg:String,val uid:Int,val signature:String,val installed:Long,val updated:Long,val apk:String)
    private data class Client(val id:String,val pid:Int,val callback:IShizukuApplication,val death:IBinder.DeathRecipient,
                              var allowed:Boolean=false,var pending:Int?=null)
    private fun noManager(){
        check(!closed&&Process.myUid()==2000){"Bridge unavailable"}
        try{pm.getPackageInfo(AppBridgePolicy.MANAGER,0);error("Official Shizuku is installed; stop the experiment and use the official manager")}
        catch(_:PackageManager.NameNotFoundException){}
    }
    private fun ownerActive(){
        check(DumpRunner(2000,256).use{it.run(listOf("/system/bin/am","get-current-user"))}.trim()=="0"){"Android owner profile must be active"}
    }
    @Suppress("DEPRECATION")
    private fun identity(pkg:String):Identity {
        noManager()
        require(pkg!=managerPackage&&pkg!=AppBridgePolicy.MANAGER&&pkg.length in 3..255)
        val info=pm.getPackageInfo(pkg,PackageManager.GET_PERMISSIONS or PackageManager.GET_PROVIDERS or PackageManager.GET_SIGNING_CERTIFICATES)
        val app=checkNotNull(info.applicationInfo)
        val uid=app.uid
        val providers=info.providers.orEmpty().filter{AppBridgePolicy.matchesAuthority(it.authority,pkg)}
        val eligible=providers.size==1&&providers.single().let{it.enabled&&it.exported&&it.readPermission==AppBridgePolicy.PROVIDER_PERMISSION&&it.writePermission==AppBridgePolicy.PROVIDER_PERMISSION}
        check(AppBridgePolicy.classify(info.requestedPermissions?.contains(AppBridgePolicy.CLIENT_PERMISSION)==true,providers.isNotEmpty(),eligible,app.enabled,uid in 10000..99999,pm.getPackagesForUid(uid)?.toSet()==setOf(pkg))=="candidate"){"Client identity or provider unsupported"}
        val signatures=checkNotNull(info.signingInfo).apkContentsSigners
        check(signatures.isNotEmpty()){"Client signing identity unavailable"}
        val digest=MessageDigest.getInstance("SHA-256")
        val fingerprint=signatures.map{DaemonWire.hex(digest.digest(it.toByteArray()))}.sorted().joinToString(",")
        return Identity(pkg,uid,fingerprint,info.firstInstallTime,info.lastUpdateTime,app.sourceDir)
    }
    fun deliver(pkg:String):String{
        ownerActive()
        val id=identity(pkg)
        check(endpoints.containsKey(pkg)||endpoints.size<16){"Too many test clients"}
        val existing=endpoints[pkg]
        if(existing!=null&&existing.identity!=id)error("Client changed; restart Bridge before reconnecting")
        val endpoint=existing?:Endpoint(id).also{endpoints[pkg]=it}
        // A provider can decline if it already holds another living Binder.
        // Report the actual attach callback separately, not the provider reply.
        val extras=Bundle().apply{putParcelable("moe.shizuku.privileged.api.intent.extra.BINDER",moe.shizuku.api.BinderContainer(endpoint))}
        val reply=shell.contentResolver.call(android.net.Uri.parse("content://"+pkg+".shizuku"),"sendBinder",null,extras)
        check(reply!=null){"Client provider did not respond"}
        return "Delivery attempted. Open the client and request access; then refresh this screen."
    }
    fun status():String {
        noManager()
        val out=JSONArray()
        endpoints.values.sortedBy{it.identity.pkg}.forEach{endpoint->
            endpoint.rows().forEach{out.put(it)}
        }
        return JSONObject().put("active",true).put("mode","restricted_v13").put("sessions",out).toString()
    }
    fun decision(id:String,allow:Boolean):String {
        noManager();ownerActive()
        for(endpoint in endpoints.values)if(endpoint.decide(id,allow))return if(allow)"Diagnostic access granted" else "Access denied or revoked"
        error("Session expired; refresh and reconnect")
    }
    fun close(){
        closed=true
        endpoints.values.forEach{it.close()}
        endpoints.clear()
    }
    private inner class Endpoint(val identity:Identity):Binder(){
        private val gate=Any()
        private val clients=HashMap<Int,Client>()
        init{attachInterface(null,DESCRIPTOR)}
        private fun verify(){
            check(!closed&&Binder.getCallingUid()==identity.uid&&Binder.getCallingPid()>0){"Unexpected client caller"}
            check(this@AppBridgeHandshake.identity(identity.pkg)==identity){"Client installation changed"}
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
            val death=IBinder.DeathRecipient{synchronized(gate){clients[pid]?.takeIf{it.id==id}?.let{remove(pid,it)}}}
            val c=Client(id,pid,callback,death)
            callback.asBinder().linkToDeath(death,0)
            clients[pid]=c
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
        private fun remove(pid:Int,c:Client){
            clients.remove(pid);c.allowed=false;c.pending=null
            runCatching{c.callback.asBinder().unlinkToDeath(c.death,0)}
        }
        fun close()=synchronized(gate){clients.toMap().forEach{(pid,c)->remove(pid,c)}}
        fun rows():List<JSONObject> = synchronized(gate){
            if(runCatching{this@AppBridgeHandshake.identity(identity.pkg)==identity}.getOrDefault(false).not()){
                close();return@synchronized emptyList()
            }
            if(clients.isEmpty())listOf(JSONObject().put("packageName",identity.pkg).put("state","awaiting_attach"))
            else clients.values.sortedBy{it.pid}.map{c->JSONObject().put("packageName",identity.pkg).put("pid",c.pid)
                .put("id",c.id).put("state",if(c.allowed)"allowed" else if(c.pending!=null)"pending" else "attached")}
        }
        fun decide(id:String,allow:Boolean):Boolean=synchronized(gate){
            val c=clients.values.firstOrNull{it.id==id}?:return@synchronized false
            check(this@AppBridgeHandshake.identity(identity.pkg)==identity&&c.callback.asBinder().isBinderAlive){"Client changed or disconnected"}
            if(allow)check(c.pending!=null){"Client must explicitly request permission"}
            c.allowed=allow
            val request=c.pending;c.pending=null
            try{request?.let{replyPermission(c,it,allow)}}catch(e:Exception){c.allowed=false;throw e}
            true
        }
        override fun onTransact(code:Int,data:Parcel,reply:Parcel?,flags:Int):Boolean {
            if(code==IBinder.INTERFACE_TRANSACTION)return super.onTransact(code,data,reply,flags)
            data.enforceInterface(DESCRIPTOR)
            val out=checkNotNull(reply){"Synchronous request required"}
            synchronized(gate){
                when(code){
                    18->{attach(data);out.writeNoException()}
                    3->{client();out.writeNoException();out.writeInt(13)}
                    4->{client();out.writeNoException();out.writeInt(2000)}
                    5->{permit();val permission=data.readString()?:error("Missing permission");out.writeNoException();out.writeInt(pm.checkPermission(permission,"com.android.shell"))}
                    9->{client();out.writeNoException();out.writeString("u:r:shell:s0")}
                    15->{
                        val c=client();val request=data.readInt()
                        if(c.allowed)replyPermission(c,request,true)
                        else if(c.pending==null)c.pending=request
                        else if(c.pending!=request)replyPermission(c,request,false)
                        out.writeNoException()
                    }
                    16->{val c=client();out.writeNoException();out.writeInt(if(c.allowed)1 else 0)}
                    17->{client();out.writeNoException();out.writeInt(0)}
                    8->{
                        permit()
                        val command=data.createStringArray()?:error("Missing command")
                        val env=data.createStringArray()
                        val dir=data.readString()
                        val argv=AppBridgeExecutionPolicy.diagnostic(command.toList(),env?.toList(),dir)
                            ?:error("This experiment supports only id, and getprop ro.build.version.sdk. Other processes and UserService are disabled.")
                        val callerPid=Binder.getCallingPid()
                        val token=Binder.clearCallingIdentity()
                        try{
                            val result=DumpRunner(2000,1024).use{it.run(argv)}
                            out.writeNoException();out.writeStrongBinder(CompletedDiagnostic(result,identity.uid,callerPid).asBinder())
                        }finally{Binder.restoreCallingIdentity(token)}
                    }
                    // No raw Binder forwarding, arbitrary process launches, property writes,
                    // UserService or manager operations until separate device audits succeed.
                    else->throw SecurityException("Operation not supported by QTools diagnostic bridge")
                }
            }
            return true
        }
    }
    private class CompletedDiagnostic(private val result:String,private val uid:Int,private val pid:Int):IRemoteProcess.Stub(){
        private fun verify(){check(Binder.getCallingUid()==uid&&Binder.getCallingPid()==pid){"Unexpected process caller"}}
        private var taken=false
        override fun getOutputStream():ParcelFileDescriptor{verify();return ParcelFileDescriptor.open(File("/dev/null"),ParcelFileDescriptor.MODE_WRITE_ONLY)}
        @Synchronized override fun getInputStream():ParcelFileDescriptor{
            verify();check(!taken){"Output already consumed"};taken=true
            return pipe(result)
        }
        override fun getErrorStream():ParcelFileDescriptor{verify();return pipe("")}
        private fun pipe(s:String):ParcelFileDescriptor{
            val fds=ParcelFileDescriptor.createPipe()
            try{ParcelFileDescriptor.AutoCloseOutputStream(fds[1]).use{it.write(s.toByteArray(Charsets.UTF_8))};return fds[0]}
            catch(e:Exception){fds[0].close();throw e}
        }
        override fun waitFor():Int{verify();return 0}
        override fun exitValue():Int{verify();return 0}
        override fun destroy(){verify()}
        override fun alive():Boolean{verify();return false}
        override fun waitForTimeout(timeout:Long,unit:String?):Boolean{verify();return true}
    }
    companion object {private const val DESCRIPTOR="moe.shizuku.server.IShizukuService"}
}
