package com.qtools.originos

import android.content.Context
import android.os.Binder
import android.os.Build
import android.os.Process
import android.os.SystemClock
import org.json.JSONObject
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

class TouchEngineService(private val context:Context):ITouchEngineService.Stub(){
    private val backend=lazy{TouchEngineBackend(context.applicationInfo.uid)}
    override fun exchange(raw:String):String{
        check(Binder.getCallingUid()==context.applicationInfo.uid&&Process.myUid()==2000){"Authorized owner shell required"}
        return backend.value.exchange(raw)
    }
    override fun destroy(){try{if(backend.isInitialized())backend.value.close()}finally{kotlin.system.exitProcess(0)}}
}

/** Both Domain and Shizuku use this bounded, typed backend. The fixed native
 * service executable marshals Binder parcels; no hidden Java API or raw RPC. */
internal class TouchEngineBackend(private val owner:Int):AutoCloseable{
    private val runner=DumpRunner(4000,1_000_000)
    private val timer=ScheduledThreadPoolExecutor(1){r->Thread(r,"qtools-touch-session").apply{isDaemon=true}}.apply{removeOnCancelPolicy=true}
    private var reset:ScheduledFuture<*>?=null
    private var owns=false
    private var deadline=0L
    private var last="No session requested"
    private var closed=false
    private val vendor get()=listOf(Build.BRAND,Build.MANUFACTURER).any{it.equals("vivo",true)||it.equals("iqoo",true)}
    private fun cmd(vararg args:String):String{
        val out=runner.run(args.toList()).trimEnd('\r','\n')
        check(!Regex("(?im)^\\s*(Error|Exception|SecurityException|Permission denial|Permission denied|Failed to)\\b").containsMatchIn(out)){"Touch request rejected: "+out.take(160)}
        return out
    }
    private fun guard(){
        check(!closed&&Process.myUid()==2000&&owner in 10000..99999){"Authorized owner shell required"}
        check(cmd("/system/bin/am","get-current-user").trim()=="0"){"Android owner profile must be active"}
    }
    private fun property(key:String)=cmd("/system/bin/getprop",key).trim()
    private fun rowList(table:String):String{
        val out=cmd("/system/bin/settings","--user","0","list",table)
        check(out.isNotBlank()){"Settings table unavailable"}
        return out
    }
    private fun read(key:TouchEnginePolicy.Key)=TouchEnginePolicy.listedValue(rowList(key.table),key)
    private fun write(key:TouchEnginePolicy.Key,expected:String?,desired:String?){
        check(vendor){"Unsupported device vendor"}
        if(key!=TouchEnginePolicy.Key.TUNING)check(property("persist.sys.supportvivosync")=="1"){"Super Touch unsupported"}
        TouchEnginePolicy.checkedChange(key,expected,desired)
        check(read(key)==expected){"Settings changed externally"}
        if(expected==desired)return
        val cli=runCatching{
            if(desired==null)cmd("/system/bin/settings","--user","0","delete",key.table,key.row)
            else cmd("/system/bin/settings","--user","0","put",key.table,key.row,desired)
        }
        var current=read(key)
        if(current!=desired){
            check(current==expected){"Settings changed externally"}
            guard()
            check(read(key)==expected){"Settings changed before fallback"}
            if(desired==null)cmd("/system/bin/content","delete","--user","0","--uri","content://settings/"+key.table,"--where","name='"+key.row+"'")
            else cmd("/system/bin/content","insert","--user","0","--uri","content://settings/"+key.table,"--bind","name:s:"+key.row,"--bind","value:s:"+desired)
            current=read(key)
        }
        check(current==desired){"Touch setting readback mismatch: "+(cli.exceptionOrNull()?.message?:"vendor rejected request").take(120)}
    }
    private fun samplingCompatible():Boolean{
        if(!vendor||Build.FINGERPRINT!=TouchEnginePolicy.FINGERPRINT)return false
        return cmd("/system/bin/service","list").lineSequence().any{
            it.trim().matches(Regex("""\d+\s+bbk_touch_screen_service:\s*\[vivo\.app\.touchscreen\.ITouchScreen\]"""))
        }
    }
    private fun cap():Int{
        check(samplingCompatible()){"Sampling mapping not validated for this firmware"}
        return TouchEnginePolicy.capability(cmd("/system/bin/service","call",TouchEnginePolicy.SERVICE,TouchEnginePolicy.CAPABILITY.toString()))
    }
    private fun setMode(mode:Int){
        require(mode in 0..2)
        check(samplingCompatible()){"Sampling mapping not validated for this firmware"}
        TouchEnginePolicy.checkSetter(cmd("/system/bin/service","call",TouchEnginePolicy.SERVICE,TouchEnginePolicy.SET_MODE.toString(),"i32",mode.toString()))
    }
    private fun rate()=property("persist.vivo.game.high.rate.status")
    private fun game()=cmd("/system/bin/settings","--user","0","get","secure","current_game_package").trim().let{if(it=="null")"" else it}
    private fun releaseOwnership(){owns=false;deadline=0;reset?.cancel(false);reset=null}
    private fun observe(status:String){
        if(owns&&status=="0"){releaseOwnership();last="High-rate status cleared by OEM or session ended"}
    }
    private fun stopOwned(){
        if(!owns)return
        guard()
        val status=rate()
        if(status=="0"){releaseOwnership();last="Mode already cleared";return}
        check(status=="1"){"Unknown service status; recovery required"}
        check(game().isEmpty()){"A game is now reported; OEM policy preserved. Close the game before recovery"}
        setMode(0)
        check(rate()=="0"){"Reset readback mismatch; recovery required"}
        releaseOwnership()
        last="Mode 0 requested; service status cleared"
    }
    private fun start(){
        guard()
        check(!owns&&rate()=="0"&&game().isEmpty()){"Close games and clear existing high-rate state before starting"}
        val capability=cap()
        check(TouchEnginePolicy.supported(capability)){"Unsupported high-rate capability"}
        check(rate()=="0"&&game().isEmpty()){"OEM state changed before activation"}
        owns=true;deadline=SystemClock.elapsedRealtime()+TouchEnginePolicy.DURATION_MS
        try{
            reset=timer.schedule({
                synchronized(this){
                    if(owns){
                        try{stopOwned()}catch(e:Exception){deadline=0;last="Automatic reset incomplete: "+(e.message?:"unknown").take(180)}
                    }
                }
            },TouchEnginePolicy.DURATION_MS,TimeUnit.MILLISECONDS)
            setMode(capability)
            check(rate()=="1"){"High-rate status not confirmed"}
            last="Mode "+capability+" requested; service status active"
        }catch(e:Exception){
            try{stopOwned()}catch(_:Exception){deadline=0}
            throw e
        }
    }
    private fun recover(){
        guard()
        if(owns){stopOwned();return}
        val status=rate()
        if(status=="0"){last="Mode already cleared";return}
        check(status=="1"&&game().isEmpty()){"Close games and verify service state before recovery"}
        setMode(0)
        check(rate()=="0"){"Recovery readback mismatch"}
        last="Explicit recovery requested mode 0; service status cleared"
    }
    private fun snapshot():JSONObject{
        val secure=rowList("secure");val system=rowList("system")
        val values=JSONObject()
        for(key in TouchEnginePolicy.Key.entries)values.put(key.name,TouchEnginePolicy.listedValue(if(key.table=="secure")secure else system,key)?:JSONObject.NULL)
        val status=rate();observe(status)
        val capability=runCatching{cap()}
        return JSONObject().put("uid",Process.myUid()).put("vendor",vendor).put("fingerprint",Build.FINGERPRINT)
            .put("superSupport",vendor&&property("persist.sys.supportvivosync")=="1")
            .put("values",values).put("rateStatus",status).put("capability",capability.getOrNull()?:JSONObject.NULL)
            .put("rateError",capability.exceptionOrNull()?.message?:JSONObject.NULL)
            .put("owned",owns).put("remainingMs",if(owns)(deadline-SystemClock.elapsedRealtime()).coerceAtLeast(0) else 0)
            .put("currentGame",game()).put("last",last)
    }
    @Synchronized fun exchange(raw:String):String{
        require(raw.length<=100000);guard()
        val j=JSONObject(raw)
        fun value(name:String):String?{require(j.has(name));return if(j.isNull(name))null else j.getString(name)}
        val result=when(j.getString("action")){
            "status"->{require(j.length()==1);snapshot()}
            "read"->{require(j.length()==2);JSONObject().put("value",read(TouchEnginePolicy.Key.valueOf(j.getString("key")))?:JSONObject.NULL)}
            "write"->{require(j.length()==4);val key=TouchEnginePolicy.Key.valueOf(j.getString("key"));write(key,value("expected"),value("desired"));JSONObject().put("value",read(key)?:JSONObject.NULL)}
            "start"->{require(j.length()==1);start();snapshot()}
            "stop"->{require(j.length()==1);stopOwned();snapshot()}
            "recover"->{require(j.length()==1);recover();snapshot()}
            "policy"->{require(j.length()==1&&vendor);val text=cmd("/system/bin/cat","/system/etc/high_rate_package_list.json");require(text.length<=64000);JSONObject().put("policy",JSONObject(text))}
            else->error("Unknown Touch Engine operation")
        }
        return result.toString()
    }
    @Synchronized override fun close(){
        if(closed)return
        try{stopOwned()}catch(_:Exception){}
        finally{closed=true;reset?.cancel(false);timer.shutdownNow();runner.close()}
    }
}
