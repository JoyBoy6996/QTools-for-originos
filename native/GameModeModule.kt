package com.qtools.originos

import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import com.facebook.react.bridge.Promise
import com.facebook.react.bridge.ReactApplicationContext
import com.facebook.react.bridge.ReactContextBaseJavaModule
import com.facebook.react.bridge.ReactMethod
import com.facebook.react.common.LifecycleState
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class GameModeModule(private val react:ReactApplicationContext):ReactContextBaseJavaModule(react){
    override fun getName()="QToolsGameMode"
    private val worker=Executors.newSingleThreadExecutor()
    private val inventoryWorker=Executors.newSingleThreadExecutor()
    private val busy=AtomicBoolean(false)
    private val access=ToolsAccess(react,GameModeService::class.java,"game_mode_v2"){IGameModeService.Stub.asInterface(it)}
    private val prefs=react.getSharedPreferences("qtools_game_mode",android.content.Context.MODE_PRIVATE)
    private fun validate(pkg:String){
        require(GameModePolicy.validPackage(pkg)){"Invalid package"}
        @Suppress("DEPRECATION")
        val info=react.packageManager.getApplicationInfo(pkg,0)
        check(info.enabled){"Application disabled"}
        check(info.category==ApplicationInfo.CATEGORY_GAME||(info.flags and ApplicationInfo.FLAG_IS_GAME)!=0||
            react.getSharedPreferences("qtools_games",android.content.Context.MODE_PRIVATE).getStringSet("extra_games",emptySet()).orEmpty().contains(pkg)){"Select a game from your QTools game library"}
    }
    private fun provider():IGameModeService=if(DaemonProvider.selected(react))DaemonGameProxy(DaemonClient(react))else access.get()
    private fun submit(p:Promise,work:()->String){
        if(!busy.compareAndSet(false,true)){p.reject("BUSY","Game Mode operation in progress");return}
        try{DaemonProvider.beginGame()}catch(e:Exception){busy.set(false);p.reject("BUSY",e);return}
        try{worker.execute{
            var value:String?=null;var failure:Exception?=null
            try{value=work()}catch(e:Exception){failure=e}
            finally{try{access.idleAfter()}finally{DaemonProvider.endGame();busy.set(false)}}
            if(failure!=null)p.reject("GAME_MODE",failure)else p.resolve(value)
        }}catch(e:Exception){DaemonProvider.endGame();busy.set(false);p.reject("GAME_MODE",e)}
    }
    private fun foreground(){check(react.lifecycleState==LifecycleState.RESUMED&&currentActivity!=null){"Open Game Mode Editor in the foreground"}}
    private fun decorate(pkg:String,state:JSONObject):String=state
        .put("snapshot",prefs.getString("original:"+pkg,null)?:JSONObject.NULL)
        .put("profile",prefs.getString("profile:"+pkg,null)?:JSONObject.NULL)
        .put("pending",prefs.getBoolean("pending:"+pkg,false)).toString()
    private fun stage(pkg:String,before:String){
        check(!prefs.getBoolean("pending:"+pkg,false)){"Previous command outcome is uncertain; review current config and reset first"}
        val edit=prefs.edit().putBoolean("pending:"+pkg,true)
        if(!prefs.contains("original:"+pkg))edit.putString("original:"+pkg,before)
        check(edit.commit()){"Could not save pre-change configuration"}
    }
    @ReactMethod fun inspect(pkg:String,p:Promise)=submit(p){validate(pkg);decorate(pkg,JSONObject(provider().inspect(pkg)))}
    @ReactMethod fun apply(pkg:String,mode:String,fps:Double,scale:Double,p:Promise)=submit(p){
        foreground();validate(pkg)
        require(mode in GameModePolicy.modes&&fps==fps.toInt().toDouble()&&scale==scale.toInt().toDouble()&&fps.toInt() in GameModePolicy.fpsValues&&scale.toInt() in GameModePolicy.scales){"Invalid configuration"}
        val service=provider();val before=service.inspect(pkg)
        val info=JSONObject(before);val available=info.getJSONArray("available")
        check(info.getBoolean("canMode")&&(0 until available.length()).any{available.getString(it)==mode}&&(mode!="custom"||info.getBoolean("canCustom"))){"Requested mode is not supported"}
        foreground();stage(pkg,before)
        val result=JSONObject(service.apply(pkg,mode,fps.toInt(),scale.toInt()))
        if(result.optBoolean("verified")){
            val profile=JSONObject().put("mode",mode).put("fps",fps.toInt()).put("scale",scale.toInt())
            check(prefs.edit().putString("profile:"+pkg,profile.toString()).putBoolean("pending:"+pkg,false).commit()){"Could not save profile; inspect current configuration"}
        }
        decorate(pkg,result)
    }
    @ReactMethod fun reset(pkg:String,p:Promise)=submit(p){
        foreground();validate(pkg);val service=provider();val before=service.inspect(pkg)
        check(JSONObject(before).getBoolean("canReset")){"Reset unsupported by firmware"}
        foreground();val edit=prefs.edit().putBoolean("pending:"+pkg,true)
        if(!prefs.contains("original:"+pkg))edit.putString("original:"+pkg,before)
        check(edit.commit()){"Could not save pre-reset configuration"}
        val result=JSONObject(service.reset(pkg))
        if(result.optBoolean("verified"))check(prefs.edit().remove("profile:"+pkg).remove("pending:"+pkg).commit()){"Could not save reset state"}
        decorate(pkg,result)
    }
    // Local package-manager enumeration only; independent of Shizuku and game mutations.
    @ReactMethod fun installedApps(p:Promise){
        try{inventoryWorker.execute{
            try{
                @Suppress("DEPRECATION")
                val apps=react.packageManager.getInstalledApplications(0)
                val rows=apps.filter{it.packageName!=react.packageName}.map{
                    JSONObject().put("packageName",it.packageName).put("label",try{it.loadLabel(react.packageManager).toString()}catch(_:Exception){it.packageName})
                }.sortedBy{it.optString("label").lowercase()}
                p.resolve(JSONArray(rows).toString())
            }catch(e:Exception){p.reject("INSTALLED_APPS",e)}
        }}catch(e:Exception){p.reject("INSTALLED_APPS",e)}
    }
    override fun invalidate(){access.close();worker.shutdown();inventoryWorker.shutdownNow();super.invalidate()}
}
