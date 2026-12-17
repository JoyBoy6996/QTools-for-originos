package com.qtools.originos

import android.content.Context
import android.os.Binder
import android.os.Bundle
import android.os.IBinder
import android.os.Parcel
import android.os.Process
import com.facebook.react.bridge.Promise
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

/** Async native result, not tied to a React instance. */
internal interface QpeResult{
    fun resolve(value:Any?)
    fun reject(code:String,error:Throwable)
    fun reject(code:String,message:String)
    companion object{
        fun react(p:Promise):QpeResult=object:QpeResult{
            override fun resolve(value:Any?){p.resolve(value)}
            override fun reject(code:String,error:Throwable){p.reject(code,error)}
            override fun reject(code:String,message:String){p.reject(code,message)}
        }
    }
}

/** Foreground proof for privilege activation; a dead or hidden UI fails closed. */
internal class QpeUiProof(private val visible:()->Boolean):Binder(){
    override fun onTransact(code:Int,data:Parcel,reply:Parcel?,flags:Int):Boolean{
        if(code!=CHECK)return super.onTransact(code,data,reply,flags)
        check(Binder.getCallingUid()==Process.myUid())
        data.enforceInterface(DESCRIPTOR)
        reply?.writeNoException()
        reply?.writeInt(if(visible())1 else 0)
        return true
    }
    companion object{
        private const val DESCRIPTOR="qtools.qpe.ui"
        private const val CHECK=IBinder.FIRST_CALL_TRANSACTION
        fun verify(b:IBinder?):Boolean{
            if(b==null)return false
            val data=Parcel.obtain();val reply=Parcel.obtain()
            return try{
                data.writeInterfaceToken(DESCRIPTOR)
                check(b.transact(CHECK,data,reply,0))
                reply.readException();reply.readInt()==1
            }catch(_:Exception){false}finally{data.recycle();reply.recycle()}
        }
    }
}

/** Explicit method allowlist; no arbitrary reflection, commands or extra polling. */
internal object QpeMonitorRpc{
    fun client(c:Context,method:String,args:Bundle=Bundle()):Any?{
        val reply=QpeProcess.call(c,"monitor."+method,args)
        return when(reply.getString("kind")){
            "string"->QpeProcess.readValue(reply)
            "boolean"->reply.getBoolean("boolean")
            "null"->null
            else->error("Unknown engine response")
        }
    }
    fun execute(c:Context,method:String,a:Bundle):Bundle{
        check(QpeProcess.isEngine(c))
        val r=QToolsRuntime.get(c)
        val future=CompletableFuture<Any?>()
        val p=object:QpeResult{
            override fun resolve(value:Any?){future.complete(value)}
            override fun reject(code:String,error:Throwable){future.completeExceptionally(IllegalStateException(code+": "+(error.message?:error.javaClass.simpleName),error))}
            override fun reject(code:String,message:String){future.completeExceptionally(IllegalStateException(code+": "+message))}
        }
        fun str(key:String)=requireNotNull(a.getString(key)){"Missing "+key}
        val foreground:()->Boolean={QpeUiProof.verify(a.getBinder("ui"))}
        when(method){
            "getQualityPreferences"->r.getQualityPreferences(p)
            "getUiPreferences"->r.getUiPreferences(p)
            "consumeUpgradeNotice"->r.consumeUpgradeNotice(p)
            "deviceDiagnostics"->r.deviceDiagnostics(p)
            "overlaySettings"->r.overlaySettings(p)
            "layers"->r.layers(p)
            "listLaunchableApps"->r.listLaunchableApps(p)
            "getIncludedGames"->r.getIncludedGames(p)
            "startSystemMonitoring"->r.startSystemMonitoring(p)
            "monitorSnapshot"->r.monitorSnapshot(p)
            "stopMonitoring"->r.stopMonitoring(p)
            "selectedProviderStatus"->r.selectedProviderStatus(p)
            "monitorConnectionStatus"->r.monitorConnectionStatus(p)
            "daemonStatus"->r.daemonStatus(p)
            "stopDaemon"->r.stopDaemon(p)
            "rotateDaemonKey"->r.rotateDaemonKey(p)
            "startDaemon"->r.startDaemon(p,foreground)
            "startWirelessDaemon"->r.startDaemon(p,foreground,true)
            "disableDebugging"->r.disableDebugging(str("target"),a.getBoolean("consent"),p,foreground)
            "prepareCommandActivation"->r.prepareCommandActivation(str("mode"),p,foreground)
            "cancelCommandActivation"->r.cancelCommandActivation(p)
            "backgroundStatus"->r.backgroundStatus(p)
            "saveQualityPreferences"->r.saveQualityPreferences(str("raw"),p)
            "renameSession"->r.renameSession(str("id"),str("name"),p)
            "saveUiPreferences"->r.saveUiPreferences(str("raw"),p)
            "hardwareDetails"->r.hardwareDetails(str("group"),p)
            "saveOverlaySettings"->r.saveOverlaySettings(str("raw"),p)
            "timeStats"->r.timeStats(str("packageName"),p)
            "captureFrameTimes"->r.captureFrameTimes(str("packageName"),p)
            "saveIncludedGames"->r.saveIncludedGames(str("raw"),p)
            "historyDetail"->r.historyDetail(str("id"),p)
            "saveSessionNote"->r.saveSessionNote(str("id"),str("note"),p)
            "deleteHistory"->r.deleteHistory(str("id"),p)
            "startMonitoring"->r.startMonitoring(str("packageName"),p)
            "listHistory"->r.listHistory(a.getInt("offset"),p)
            "controlRecording"->r.controlRecording(a.getInt("minutes"),p)
            "selectDaemon"->r.selectDaemon(a.getBoolean("enabled"),p)
            "forceStopDaemons"->r.forceStopDaemons(a.getBoolean("consent"),p,foreground)
            "recoverWirelessDaemon"->r.forceStopDaemons(a.getBoolean("consent"),p,foreground,true)
            "startAutoMonitoring"->r.startAutoMonitoring(a.getStringArrayList("packages").orEmpty().toSet(),p)
            "startOverlayMonitoring"->r.startOverlayMonitoring(a.getStringArrayList("packages").orEmpty().toSet(),p)
            else->throw IllegalArgumentException("Unsupported monitor operation")
        }
        val result=try{future.get(120,TimeUnit.SECONDS)}
        catch(e:java.util.concurrent.ExecutionException){throw IllegalStateException(e.cause?.message?:"Engine operation failed",e.cause)}
        catch(e:java.util.concurrent.TimeoutException){throw IllegalStateException("Engine request timed out; outcome may be uncertain",e)}
        catch(e:InterruptedException){Thread.currentThread().interrupt();throw e}
        return when(result){
            is String->QpeProcess.reply(c,result).apply{putString("kind","string")}
            is Boolean->Bundle().apply{putString("kind","boolean");putBoolean("boolean",result)}
            null->Bundle().apply{putString("kind","null")}
            else->error("Unsupported engine result type")
        }
    }
}
