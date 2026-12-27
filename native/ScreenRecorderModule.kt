package com.qtools.originos

import android.content.Intent
import android.provider.Settings
import android.net.Uri
import android.os.Handler
import android.os.Looper
import com.facebook.react.bridge.*
import org.json.JSONArray
import org.json.JSONObject

class ScreenRecorderModule(private val react:ReactApplicationContext):ReactContextBaseJavaModule(react){
    override fun getName()="QToolsScreenRecorder"
    private val main=Handler(Looper.getMainLooper())
    private fun ui(p:Promise,block:()->Any?){main.post{try{p.resolve(block())}catch(e:Exception){p.reject("RECORDER",e)}}}
    @ReactMethod fun status(p:Promise)=ui(p){ScreenRecorderService.snapshot(react)}
    @ReactMethod fun enable(raw:String,p:Promise)=ui(p){
        val a=currentActivity?:error("Open QTools first")
        if(!Settings.canDrawOverlays(a)){
            a.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:"+a.packageName)))
            return@ui false
        }
        val config=RecorderConfig.parse(raw)
        check(android.os.Build.VERSION.SDK_INT>=29){"Android 10 or newer required"}
        check(ScreenRecorderService.phase=="off"){"Recorder already enabled"}
        a.startForegroundService(Intent(a,ScreenRecorderService::class.java).setAction("enable").putExtra("config",config.raw))
        true
    }
    @ReactMethod fun disable(p:Promise)=ui(p){
        currentActivity?:error("Open QTools first")
        react.startService(Intent(react,ScreenRecorderService::class.java).setAction("disable"));true
    }
    @ReactMethod fun apps(p:Promise)=ui(p){
        val pm=react.packageManager
        val apps=pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),0)
            .filter{it.activityInfo.packageName!=react.packageName}.distinctBy{it.activityInfo.packageName}
            .map{JSONObject().put("packageName",it.activityInfo.packageName).put("label",it.loadLabel(pm).toString())}
        JSONArray(apps).toString()
    }
    @ReactMethod fun launch(pkg:String,p:Promise)=ui(p){
        require(ScreenRecorderPolicy.validPackage(pkg))
        val a=currentActivity?:error("Open QTools first")
        a.startActivity(a.packageManager.getLaunchIntentForPackage(pkg)?:error("App unavailable"));true
    }
    @ReactMethod fun history(p:Promise)=ui(p){JSONArray(ScreenRecorderService.history(react)).toString()}
    @ReactMethod fun open(id:String,p:Promise)=ui(p){
        check(ScreenRecorderService.history(react).any{it.getString("id")==id}){"Unknown recording"}
        val uri=ScreenRecorderService.videoUri(id)
        val a=currentActivity?:error("Open QTools first")
        a.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri,"video/mp4").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));true
    }
    @ReactMethod fun delete(id:String,p:Promise)=ui(p){
        val uri=ScreenRecorderService.videoUri(id)
        check(ScreenRecorderService.history(react).any{it.getString("id")==id}){"Unknown recording"}
        check(react.contentResolver.delete(uri,null,null)>0){"Recording could not be deleted"};true
    }
}
