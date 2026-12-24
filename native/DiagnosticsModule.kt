package com.qtools.originos

import android.content.Context
import android.os.Build
import android.os.SystemClock
import com.facebook.react.bridge.Promise
import com.facebook.react.bridge.ReactApplicationContext
import com.facebook.react.bridge.ReactContextBaseJavaModule
import com.facebook.react.bridge.ReactMethod
import com.facebook.react.common.LifecycleState
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicBoolean

/** Opt-in, UI-process only. No timers, device identifiers, raw logs or exception text. */
class DiagnosticsModule(private val react:ReactApplicationContext):ReactContextBaseJavaModule(react){
    private val prefs=react.getSharedPreferences("qtools_optional_diagnostics",Context.MODE_PRIVATE)
    private val lock=Any()
    private val worker=ThreadPoolExecutor(1,1,15,TimeUnit.SECONDS,ArrayBlockingQueue<Runnable>(1)).apply{allowCoreThreadTimeOut(true)}
    private val consentEpoch=AtomicLong(0)
    private val flushing=AtomicBoolean(false)
    private var lastFlush=-60000L
    @Volatile private var screen="none"
    @Suppress("DEPRECATION") private val version=DiagnosticsPolicy.version(try{react.packageManager.getPackageInfo(react.packageName,0).versionName.orEmpty()}catch(_:Exception){"unknown"})
    private val previous=Thread.getDefaultUncaughtExceptionHandler()
    private val crashHandler=Thread.UncaughtExceptionHandler{thread,error->
        try{if(prefs.getBoolean("consent",false))add(screen,"crash",DiagnosticsPolicy.crash(error))}catch(_:Throwable){}
        previous?.uncaughtException(thread,error)
    }
    init{
        synchronized(lock){
            if(prefs.getString("version","")!=version)prefs.edit().remove("events").putString("version",version).commit()
        }
        if(previous!=null)Thread.setDefaultUncaughtExceptionHandler(crashHandler)
    }
    override fun getName()="QToolsDiagnostics"
    override fun invalidate(){
        if(Thread.getDefaultUncaughtExceptionHandler()===crashHandler)Thread.setDefaultUncaughtExceptionHandler(previous)
        worker.shutdownNow()
        super.invalidate()
    }
    @ReactMethod fun enabled(p:Promise){p.resolve(prefs.getBoolean("consent",false))}
    // Absence is different from an explicit decline. This preference survives upgrades.
    @ReactMethod fun consentDecision(p:Promise){
        synchronized(lock){
            p.resolve(if(!prefs.contains("consent"))"undecided" else if(prefs.getBoolean("consent",false))"allowed" else "declined")
        }
    }
    @ReactMethod fun setEnabled(value:Boolean,p:Promise){
        synchronized(lock){
            val edit=prefs.edit().putBoolean("consent",value)
            if(!value)edit.remove("events")
            if(edit.commit()){consentEpoch.incrementAndGet();p.resolve(value)} else p.reject("DIAGNOSTICS","Unable to save diagnostic preference")
        }
    }
    private fun pending():JSONObject=try{JSONObject(prefs.getString("events","{}")?:"{}")}catch(_:Exception){JSONObject()}
    private fun add(tool:String,event:String,outcome:String){
        if(!DiagnosticsPolicy.valid(tool,event,outcome))return
        synchronized(lock){
            if(!prefs.getBoolean("consent",false))return
            val events=pending()
            val key="$tool|$event|$outcome"
            if(events.length()>=64&&!events.has(key))return
            events.put(key,(events.optInt(key)+1).coerceAtMost(100))
            prefs.edit().putString("events",events.toString()).commit()
        }
    }
    @ReactMethod fun route(tool:String){
        screen=tool.takeIf{it in DiagnosticsPolicy.tools}?:"none"
    }
    @ReactMethod fun record(tool:String,event:String,outcome:String){try{add(tool,event,outcome)}catch(_:Exception){}}
    @ReactMethod fun flush(force:Boolean){
        if(!prefs.getBoolean("consent",false)||react.lifecycleState!=LifecycleState.RESUMED||!flushing.compareAndSet(false,true))return
        val epoch=consentEpoch.get()
        try{worker.execute{
            try{
                val batch=synchronized(lock){
                    if(epoch!=consentEpoch.get()||!prefs.getBoolean("consent",false)||react.lifecycleState!=LifecycleState.RESUMED)return@execute
                    val events=pending()
                    val now=SystemClock.elapsedRealtime()
                    if(events.length()==0||(!force&&(now-lastFlush<60000L||events.keys().asSequence().sumOf{events.optInt(it)}<5)))return@execute
                    // Best-effort at-most-once: remove before a network attempt, never retry ambiguous requests.
                    if(!prefs.edit().remove("events").commit())return@execute
                    lastFlush=now
                    events
                }
                val rows=JSONArray()
                for(key in batch.keys()){
                    val parts=key.split('|')
                    if(parts.size==3&&DiagnosticsPolicy.valid(parts[0],parts[1],parts[2]))
                        rows.put(JSONObject().put("tool",parts[0]).put("event",parts[1]).put("outcome",parts[2]).put("count",batch.optInt(key).coerceIn(1,100)))
                }
                if(rows.length()==0||epoch!=consentEpoch.get()||!prefs.getBoolean("consent",false)||react.lifecycleState!=LifecycleState.RESUMED)return@execute
                val origin=try{
                    if(Build.MANUFACTURER.lowercase(java.util.Locale.ROOT) in setOf("vivo","iqoo")){
                        val proc=ProcessBuilder("/system/bin/getprop","ro.vivo.os.version").start()
                        try{DiagnosticsPolicy.originMajor(proc.inputStream.bufferedReader().use{it.readLine().orEmpty()})}finally{proc.destroy()}
                    }else 0
                }catch(_:Exception){0}
                val payload=JSONObject().put("version",version).put("model",DiagnosticsPolicy.model(Build.MANUFACTURER,Build.MODEL)).put("sdk",Build.VERSION.SDK_INT.coerceIn(16,100)).put("origin",origin).put("events",rows)
                if(epoch!=consentEpoch.get()||!prefs.getBoolean("consent",false)||react.lifecycleState!=LifecycleState.RESUMED)return@execute
                val conn=URL("https://ktsynolgzdkysyrkrmwk.supabase.co/functions/v1/qtools-diagnostics").openConnection() as HttpURLConnection
                try{
                    conn.requestMethod="POST";conn.connectTimeout=5000;conn.readTimeout=5000;conn.instanceFollowRedirects=false;conn.doOutput=true
                    conn.setRequestProperty("Content-Type","application/json")
                    val bytes=payload.toString().toByteArray(Charsets.UTF_8)
                    conn.setFixedLengthStreamingMode(bytes.size)
                    if(epoch!=consentEpoch.get()||!prefs.getBoolean("consent",false)||react.lifecycleState!=LifecycleState.RESUMED)return@execute
                    conn.outputStream.use{it.write(bytes)}
                    conn.responseCode
                }finally{conn.disconnect()}
            }catch(_:Exception){}finally{flushing.set(false)}
        }}catch(_:Exception){flushing.set(false)}
    }
}
