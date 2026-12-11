package com.qtools.originos

import android.content.pm.ApplicationInfo
import android.content.Intent
import android.os.Build
import com.facebook.react.bridge.LifecycleEventListener
import com.facebook.react.bridge.Promise
import com.facebook.react.bridge.ReactApplicationContext
import com.facebook.react.bridge.ReactContextBaseJavaModule
import com.facebook.react.bridge.ReactMethod
import com.facebook.react.common.LifecycleState
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executors

class FrameEngineModule(private val react:ReactApplicationContext):ReactContextBaseJavaModule(react),LifecycleEventListener{
    override fun getName()="QToolsFrameEngine"
    private val worker=Executors.newSingleThreadExecutor()
    override fun initialize(){super.initialize();react.addLifecycleEventListener(this)}
    override fun onHostResume(){runCatching{FrameEngineRuntime.ensure(react)}}
    override fun onHostPause(){}
    override fun onHostDestroy(){}
    private fun submit(p:Promise,work:()->String){
        try{worker.execute{try{p.resolve(work())}catch(e:Exception){p.reject("FRAME_ENGINE",e)}}}
        catch(e:Exception){p.reject("FRAME_ENGINE",e)}
    }
    private fun foreground(){check(react.lifecycleState==LifecycleState.RESUMED&&currentActivity!=null){"Open Frame Interpolation & Super Resolution in the foreground"}}
    private fun homePackages():Set<String>{
        @Suppress("DEPRECATION")
        return react.packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),0)
            .map{it.activityInfo.packageName}.toSet()
    }
    private fun eligible(info:ApplicationInfo,homes:Set<String>)=info.enabled&&info.packageName!=react.packageName&&
        info.packageName !in homes&&(info.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP))==0
    @ReactMethod fun installedApps(p:Promise)=submit(p){
        @Suppress("DEPRECATION")
        val apps=react.packageManager.getInstalledApplications(0)
        val homes=homePackages()
        JSONArray(apps.filter{eligible(it,homes)}.map{
            JSONObject().put("packageName",it.packageName).put("label",runCatching{it.loadLabel(react.packageManager).toString()}.getOrDefault(it.packageName))
        }.sortedBy{it.getString("label").lowercase()}).toString()
    }
    @ReactMethod fun status(p:Promise)=submit(p){FrameEngineRuntime.state(react)}
    @ReactMethod fun save(raw:String,p:Promise)=submit(p){
        foreground()
        val cfg=FrameEngineConfig.parse(raw)
        check(!cfg.enabled||Build.VERSION.SDK_INT>=31){"Frame Interpolation & Super Resolution requires Android 12 or newer"}
        val homes=homePackages()
        for(profile in cfg.profiles){
            @Suppress("DEPRECATION")
            val info=react.packageManager.getApplicationInfo(profile.pkg,0)
            check(eligible(info,homes)){"Not an enabled user app: "+profile.pkg}
        }
        foreground();FrameEngineRuntime.save(react,cfg)
        FrameEngineRuntime.ensure(react);FrameEngineRuntime.state(react)
    }
    /** Patch the latest persisted config, not a stale screen snapshot. */
    @ReactMethod fun edit(raw:String,p:Promise)=submit(p){
        foreground()
        require(raw.length<=4096)
        val action=JSONObject(raw)
        FrameEngineRuntime.edit(react){old->
            val next=FrameEngineEdit.apply(old,action)
            check(!next.enabled||Build.VERSION.SDK_INT>=31){"FI & SR requires Android 12 or newer"}
            val changed=next.profiles.filter{it !in old.profiles}
            if(changed.isNotEmpty()){
                val homes=homePackages()
                for(profile in changed){
                    @Suppress("DEPRECATION")
                    val info=react.packageManager.getApplicationInfo(profile.pkg,0)
                    check(eligible(info,homes)){"Not an enabled user app: "+profile.pkg}
                }
            }
            foreground()
            next
        }
        FrameEngineRuntime.ensure(react);FrameEngineRuntime.state(react)
    }
    @ReactMethod fun stop(p:Promise)=submit(p){
        // Emergency stop does not depend on the application inventory.
        FrameEngineRuntime.stop(react);FrameEngineRuntime.ensure(react);FrameEngineRuntime.state(react)
    }
    override fun invalidate(){react.removeLifecycleEventListener(this);worker.shutdown();super.invalidate()}
}
