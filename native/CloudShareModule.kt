package com.qtools.originos

import android.content.Context
import android.os.Bundle
import android.util.Base64
import com.facebook.react.bridge.Promise
import com.facebook.react.bridge.ReactApplicationContext
import com.facebook.react.bridge.ReactContextBaseJavaModule
import com.facebook.react.bridge.ReactMethod
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.SecureRandom
import java.util.UUID
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** UI process only; no service, recurring job, or connection to monitoring cadence. */
class CloudShareModule(private val react: ReactApplicationContext): ReactContextBaseJavaModule(react) {
    private val prefs=react.getSharedPreferences("qtools_cloud_links",Context.MODE_PRIVATE)
    private val worker=ThreadPoolExecutor(1,1,15,TimeUnit.SECONDS,ArrayBlockingQueue<Runnable>(2)).apply{allowCoreThreadTimeOut(true)}
    override fun getName()="QToolsCloud"
    override fun invalidate(){worker.shutdownNow();super.invalidate()}
    private fun submit(p:Promise,work:()->Any?){
        try{worker.execute{try{p.resolve(work())}catch(e:Exception){p.reject("CLOUD",e.message?:"Cloud operation failed")}}}
        catch(_:Exception){p.reject("CLOUD_BUSY","Another cloud operation is running")}
    }
    private fun key(id:String):String{
        require(id.isNotBlank()&&id.length<=200){"Invalid session"}
        return "share:"+id
    }
    private fun credentials(id:String):JSONObject?=prefs.getString(key(id),null)?.let(::JSONObject)
    private fun createCredentials(id:String):JSONObject{
        val secret=ByteArray(32).also{SecureRandom().nextBytes(it)}.joinToString(""){(it.toInt() and 255).toString(16).padStart(2,'0')}
        val value=JSONObject().put("id",UUID.randomUUID().toString()).put("token",secret)
        check(prefs.edit().putString(key(id),value.toString()).commit()){"Unable to save link credentials"}
        return value
    }
    private fun JSONObject.removeLocalFlag()=apply{remove("confirmed")}
    private fun confirm(id:String,c:JSONObject){
        c.put("confirmed",true)
        check(prefs.edit().putString(key(id),c.toString()).commit()){"Unable to save shared link"}
    }
    private fun link(c:JSONObject)=BASE+"/report/"+c.getString("id")
    private fun request(path:String,body:JSONObject):Int{
        val conn=URL(BASE+"/"+path).openConnection() as HttpURLConnection
        try{
            conn.requestMethod="POST";conn.connectTimeout=10000;conn.readTimeout=30000;conn.instanceFollowRedirects=false;conn.doOutput=true
            conn.setRequestProperty("Content-Type","application/json")
            val bytes=body.toString().toByteArray(Charsets.UTF_8)
            conn.setFixedLengthStreamingMode(bytes.size)
            conn.outputStream.use{it.write(bytes)}
            val status=conn.responseCode
            if(status in 200..299||status==404)return status
            error(when(status){429->"Too many requests. Try again later.";507->"Cloud storage is full. Try again later.";409->"Link credentials conflict. Revoke the link and try again.";413,400->"Report is too large or invalid.";else->"Cloud sharing unavailable (HTTP "+status+")."})
        }finally{conn.disconnect()}
    }
    @ReactMethod fun shareSession(id:String,presentation:String,p:Promise)=submit(p){
        require(presentation.length<=12000000){"Report is too large for cloud sharing"}
        val existing=credentials(id)
        if(existing!=null&&request("share",JSONObject(existing.toString()).removeLocalFlag())==200){
            confirm(id,existing);return@submit link(existing)
        }
        // Reuse an outstanding credential after a lost response; explicit revoke rotates it.
        val c=if(existing==null||existing.optBoolean("confirmed"))createCredentials(id) else existing
        val item=JSONObject(QpeMonitorRpc.client(react,"historyDetail",Bundle().apply{putString("id",id)}) as String)
        require(item.optString("historyStatus")!="recording"){"Finish recording before sharing"}
        var file:java.io.File?=null
        try{
            val generated=ReportExport.write(react,item,"pdf",presentation)
            file=generated
            require(generated.length() in 1L..2097152L){"Cloud reports must be at most 2 MB. Share a local PDF instead."}
            val body=JSONObject(c.toString()).removeLocalFlag().put("pdf",Base64.encodeToString(generated.readBytes(),Base64.NO_WRAP))
            check(request("share",body) in 200..299){"Unable to upload report"}
            confirm(id,c)
            link(c)
        }finally{file?.delete()}
    }
    @ReactMethod fun hasShare(id:String,p:Promise){try{p.resolve(credentials(id)!=null)}catch(e:Exception){p.reject("CLOUD",e)}}
    @ReactMethod fun revokeShare(id:String,p:Promise)=submit(p){
        val c=credentials(id)?:return@submit true
        check(request("revoke",JSONObject(c.toString()).removeLocalFlag()) in 200..299){"Unable to revoke link"}
        check(prefs.edit().remove(key(id)).commit()){"Unable to remove local link"}
        true
    }
    @ReactMethod fun getUpdateCache(p:Promise){p.resolve(prefs.getString("update_cache","")?:"")}
    @ReactMethod fun saveUpdateCache(raw:String,p:Promise)=submit(p){
        require(raw.length<=262144)
        check(prefs.edit().putString("update_cache",raw).commit())
        true
    }
    @ReactMethod fun appVersionCode(p:Promise){
        try{
            @Suppress("DEPRECATION") val info=react.packageManager.getPackageInfo(react.packageName,0)
            @Suppress("DEPRECATION") val code=if(android.os.Build.VERSION.SDK_INT>=28)info.longVersionCode else info.versionCode.toLong()
            p.resolve(code.toDouble())
        }catch(e:Exception){p.reject("VERSION",e)}
    }
    companion object{
        private const val BASE="https://ktsynolgzdkysyrkrmwk.supabase.co/functions/v1/qtools-cloud"
    }
}
