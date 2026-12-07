package com.qtools.originos

import android.Manifest
import android.app.KeyguardManager
import android.app.SearchManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.Process
import android.os.SystemClock
import android.os.UserHandle
import android.provider.Settings
import android.util.AtomicFile
import android.view.InputEvent
import android.view.KeyEvent
import com.facebook.react.bridge.Promise
import com.facebook.react.bridge.ReactApplicationContext
import com.facebook.react.bridge.ReactContextBaseJavaModule
import com.facebook.react.bridge.ReactMethod
import com.facebook.react.common.LifecycleState
import org.json.JSONObject
import org.lsposed.hiddenapibypass.HiddenApiBypass
import rikka.shizuku.Shizuku
import rikka.shizuku.ShizukuBinderWrapper
import rikka.shizuku.SystemServiceHelper
import java.io.File
import java.lang.reflect.InvocationTargetException
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** Beta, owner-user only. No modem writes, arbitrary component input or automatic launch. */
class NetworkLockModule(private val react:ReactApplicationContext):ReactContextBaseJavaModule(react){
    override fun getName()="QToolsNetworkLock"
    private val app=react.applicationContext
    private val store=Journal(app)
    private enum class Target(val componentClass:String){
        RAT("Cellinfo_Lockrat_Lockband"),BAND("BandLockActivity");
        val component get()=ComponentName(PACKAGE,PACKAGE+"."+componentClass)
    }
    companion object {
        private const val PACKAGE="com.vivo.networkstate"
        private const val WSS=Manifest.permission.WRITE_SECURE_SETTINGS
        // Process-wide, not tied to the RN screen or a recreated React context.
        private val worker=Executors.newSingleThreadExecutor()
        private val active=AtomicBoolean(false)
    }
    private fun owner()=Build.VERSION.SDK_INT>=28&&Process.myUserHandle()==UserHandle.getUserHandleForUid(1000)
    private fun authorized()=try{Shizuku.pingBinder()&&!Shizuku.isPreV11()&&Shizuku.getUid()==2000&&Shizuku.checkSelfPermission()==PackageManager.PERMISSION_GRANTED}catch(_:Exception){false}
    private fun daemonSelected()=DaemonProvider.selected(app)
    private fun daemonState()=try{DaemonClient(app).status(1800)}catch(_:Exception){null}
    private fun providerReady()=if(daemonSelected())daemonState()!=null else authorized()
    private fun secure()=app.checkSelfPermission(WSS)==PackageManager.PERMISSION_GRANTED
    private fun foreground(){
        check(react.lifecycleState==LifecycleState.RESUMED&&currentActivity!=null){"Open QTools in the foreground first"}
        check(app.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked==false){"Unlock the device first"}
    }
    @Suppress("DEPRECATION")
    private fun available(target:Target):Boolean=try{
        val a=app.packageManager.getActivityInfo(target.component,0)
        a.enabled&&a.applicationInfo.enabled&&a.applicationInfo.uid==1000&&
            (a.applicationInfo.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP))!=0
    }catch(_:Exception){false}
    @Suppress("DEPRECATION")
    private fun status():String {
        val version=try{app.packageManager.getPackageInfo(PACKAGE,0).versionName}catch(_:Exception){null}
        val daemon=daemonSelected()
        val state=if(daemon)daemonState() else null
        return JSONObject().put("owner",owner()).put("shizuku",authorized()).put("provider",if(daemon)"daemon" else "shizuku")
            .put("connected",if(daemon)state!=null else authorized()).put("monitoring",state?.optBoolean("monitoring")==true).put("secure",secure())
            .put("version",version?:JSONObject.NULL).put("rat",owner()&&available(Target.RAT))
            .put("band",owner()&&available(Target.BAND)).put("recovery",store.pending())
            .put("busy",active.get()).toString()
    }
    private val statusWorker=Executors.newSingleThreadExecutor()
    @ReactMethod fun status(p:Promise){try{statusWorker.execute{try{p.resolve(status())}catch(e:Exception){p.reject("NETWORK_LOCK",e)}}}catch(e:Exception){p.reject("NETWORK_LOCK",e)}}
    override fun invalidate(){statusWorker.shutdownNow();super.invalidate()}
    private fun submit(p:Promise,work:()->String){
        if(!active.compareAndSet(false,true)){p.reject("BUSY","Network Lock is already working");return}
        try{worker.execute{
            try{p.resolve(work())}
            catch(e:Exception){p.reject("NETWORK_LOCK",e.message?:e.javaClass.simpleName,e)}
            catch(e:LinkageError){p.reject("NETWORK_LOCK","Required platform API is unavailable",e)}
            finally{active.set(false)}
        }}catch(e:Exception){active.set(false);p.reject("NETWORK_LOCK",e)}
    }
    private fun exemptions(){
        check(Build.VERSION.SDK_INT>=28)
        check(HiddenApiBypass.addHiddenApiExemptions(
            "Landroid/app/SearchManager;",
            "Landroid/content/pm/IPackageManager;",
            "Landroid/content/pm/IPackageManager\$Stub;",
            "Landroid/hardware/input/IInputManager;",
            "Landroid/hardware/input/IInputManager\$Stub;",
            "Landroid/os/InputEventInjectionSync;"
        )){"Hidden API access unavailable"}
    }
    private fun invoke(method:java.lang.reflect.Method,receiver:Any?,vararg args:Any?):Any?{
        try{return method.invoke(receiver,*args)}
        catch(e:InvocationTargetException){throw (e.targetException as? Exception?:e)}
    }
    private fun remote(name:String,service:String):Pair<Class<*>,Any>{
        check(authorized()){"Connect and authorize Shizuku (shell UID 2000)"}
        val binder=checkNotNull(SystemServiceHelper.getSystemService(service)){"System service unavailable"}
        val iface=Class.forName(name)
        val stub=Class.forName(name+"\$Stub")
        val target=checkNotNull(invoke(stub.getMethod("asInterface",IBinder::class.java),null,ShizukuBinderWrapper(binder)))
        return iface to target
    }
    private fun grant(){
        if(secure())return
        if(daemonSelected())DaemonClient(app).call("network.grant")
        else {
            val (type,service)=remote("android.content.pm.IPackageManager","package")
            invoke(type.getMethod("grantRuntimePermission",String::class.java,String::class.java,Int::class.javaPrimitiveType!!),service,app.packageName,WSS,0)
        }
        check(secure()){"Secure settings grant was rejected"}
    }
    private fun primary(){
        val manager=checkNotNull(app.getSystemService(SearchManager::class.java))
        val method=SearchManager::class.java.getMethod("launchAssist",Bundle::class.java)
        invoke(method,manager,Bundle())
    }
    private fun assistKey(){
        val (type,service)=remote("android.hardware.input.IInputManager","input")
        val method=type.getMethod("injectInputEvent",InputEvent::class.java,Int::class.javaPrimitiveType!!)
        val mode=Class.forName("android.os.InputEventInjectionSync").getField("WAIT_FOR_FINISHED").getInt(null)
        val down=SystemClock.uptimeMillis()
        fun send(action:Int){
            val key=KeyEvent(down,SystemClock.uptimeMillis(),action,KeyEvent.KEYCODE_ASSIST,0)
            check(invoke(method,service,key,mode)==true){"Assist input rejected"}
        }
        try{send(KeyEvent.ACTION_DOWN)}finally{send(KeyEvent.ACTION_UP)}
    }
    private fun trigger():String{
        try{return try{primary();"SearchManager"}catch(e:Exception){
            // Fall back only for a missing/denied primary API, never for an
            // ambiguous Binder or transport failure which may have queued a launch.
            if(e !is NoSuchMethodException&&e !is IllegalAccessException&&e !is SecurityException)throw e
            check(providerReady()){"Primary assist unavailable and selected provider disconnected"}
            foreground()
            if(daemonSelected())DaemonClient(app).call("network.assist") else assistKey()
            "Assist key"
        }}finally{SystemClock.sleep(500)}
    }
    @ReactMethod fun launch(target:String,consent:Boolean,p:Promise)=submit(p){
        check(consent){"Explicit launch consent required"}
        val selection=when(target){"rat"->Target.RAT;"band"->Target.BAND;else->error("Unsupported network target")}
        check(owner()){"Only Android 9+ owner user is supported"}
        check(!store.pending()){"Restore the original assistant first"}
        check(available(selection)){"NetworkState target missing, disabled or not a trusted system package"}
        foreground()
        DaemonProvider.beginGame()
        try{
            check(providerReady()){"Connect the selected privilege provider (shell UID 2000)"}
            if(daemonSelected())check(!DaemonClient(app).status().optBoolean("monitoring")){"Stop FPS monitoring before opening Network Lock"}
            exemptions();grant()
            foreground()
            val result=NetworkLockTransaction.launch(store,selection.component.flattenToString()){trigger()}
            JSONObject().put("requested",result.requested).put("trigger",result.trigger?:JSONObject.NULL)
                .put("error",result.error?:JSONObject.NULL).put("cleanup",result.cleanup?.name?:JSONObject.NULL)
                .put("recovery",store.pending()).toString()
        }finally{DaemonProvider.endGame()}
    }
    @ReactMethod fun recover(consent:Boolean,p:Promise)=submit(p){
        check(consent){"Explicit recovery consent required"}
        check(owner()){"Only the owner user is supported"}
        foreground()
        check(store.pending()){"No pending assistant recovery"}
        DaemonProvider.beginGame()
        try{
            if(!secure()){check(providerReady()){"Authorize the selected provider to restore the assistant"};exemptions();grant()}
            val result=NetworkLockTransaction.recover(store)
            JSONObject().put("cleanup",result.name).put("recovery",store.pending()).toString()
        }finally{DaemonProvider.endGame()}
    }
    private class Journal(private val context:Context):AssistantStore {
        private val journalPath=File(context.noBackupFilesDir,"network-lock-assistant.json")
        private val file=AtomicFile(journalPath)
        override fun current()=Settings.Secure.getString(context.contentResolver,"assistant")
        override fun write(value:String?)=Settings.Secure.putString(context.contentResolver,"assistant",value)
        // AtomicFile.exists() is not part of the public Android SDK. A legacy
        // backup may also hold a committed journal after an interrupted write.
        override fun pending():Boolean=journalPath.exists()||File(journalPath.path+".bak").exists()
        override fun snapshot():AssistantSnapshot{
            val j=JSONObject(file.readFully().toString(Charsets.UTF_8))
            check(j.has("previous")&&j.has("temporary")){"Invalid recovery journal"}
            val temporary=j.getString("temporary")
            check(Target.values().any{it.component.flattenToString()==temporary}){"Invalid recovery target"}
            return AssistantSnapshot(if(j.isNull("previous"))null else j.getString("previous"),temporary)
        }
        override fun save(value:AssistantSnapshot){
            val data=JSONObject().put("previous",value.previous?:JSONObject.NULL).put("temporary",value.temporary)
            val out=file.startWrite()
            try{out.write(data.toString().toByteArray(Charsets.UTF_8));file.finishWrite(out)}
            catch(e:Exception){file.failWrite(out);throw e}
            check(snapshot()==value){"Recovery journal could not be verified"}
        }
        override fun clear(){file.delete();check(!pending()){"Recovery journal could not be removed"}}
    }
}
