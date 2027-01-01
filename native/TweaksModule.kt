package com.qtools.originos

import android.os.Build
import android.content.Context
import com.facebook.react.bridge.Promise
import com.facebook.react.bridge.ReactApplicationContext
import com.facebook.react.bridge.ReactContextBaseJavaModule
import com.facebook.react.bridge.ReactMethod
import com.facebook.react.common.LifecycleState
import org.json.JSONObject
import java.util.concurrent.Executors

class TweaksModule(private val react:ReactApplicationContext):ReactContextBaseJavaModule(react){
    override fun getName()="QToolsTweaks"
    private val worker=Executors.newSingleThreadExecutor()
    // Reuse the old preference file so an active request remains recoverable after upgrade.
    private val retired=RetiredTouchRecovery(react)
    private val ratePrefs=react.getSharedPreferences("touch_engine_rate_v1",Context.MODE_PRIVATE)
    private fun rateOwner()=ratePrefs.getString("backend",null)?.let{if(it=="Shizuku")"Domain" else it}
    private fun rateRecordMatchesDevice()=runCatching{DeviceCompatibility.sameDevice(ratePrefs.getString("fingerprint",null),Build.FINGERPRINT)&&ratePrefs.getInt("user",android.os.Process.myUid()/100000)==android.os.Process.myUid()/100000}.getOrDefault(false)
    private fun clearRate(){check(ratePrefs.edit().clear().commit()){"Could not clear sampling recovery record"}}
    private fun foreground(){check(react.lifecycleState==LifecycleState.RESUMED&&currentActivity!=null){"Open System Tweaks in the foreground"}}
    private fun submit(p:Promise,work:(Backend)->String){
        try{worker.execute{
            var held=false
            var result:String?=null
            var failure:Exception?=null
            try{
                foreground()
                DaemonProvider.beginGame();held=true
                val daemon=DaemonProvider.selected(react)
                val send:(String)->String=run{
                    val client=DaemonClient(react)
                    val invoke:(String)->String={raw->client.call("tweaks.exchange",JSONObject().put("raw",raw),timeoutOverrideMs=30000L)}
                    invoke
                }
                result=work(Backend(daemon,send))
            }catch(e:Exception){failure=e}
            finally{
                try{run{if(held)DaemonProvider.endGame()}}
                catch(e:Exception){if(failure==null)failure=e}
            }
            // Release the provider gate before resolving/rejecting: the UI can
            // immediately refresh after a failure without racing this operation.
            val error=failure
            if(error!=null)p.reject("SYSTEM_TWEAKS",error)else p.resolve(result)
        }}catch(e:Exception){p.reject("SYSTEM_TWEAKS",e)}
    }
    private class Backend(val daemon:Boolean,private val send:(String)->String):TweaksTransaction.Settings,RetiredTouchRecovery.IO{
        private fun request(j:JSONObject)=JSONObject(send(j.toString()))
        private fun value(j:JSONObject,k:String):String?{require(j.has(k));return if(j.isNull(k))null else j.getString(k)}
        val name get()="Domain"
        fun snapshot()=request(JSONObject().put("action","snapshot"))
        fun enhancedStatus()=request(JSONObject().put("action","enhancedStatus"))
        fun enhancedSet(enabled:Boolean)=request(JSONObject().put("action","enhancedSet").put("enabled",enabled))
        override fun read(key:RetiredTouchProfilePolicy.Key)=value(request(JSONObject().put("action","retiredRead").put("key",key.name)),"value")
        override fun restore(key:RetiredTouchProfilePolicy.Key,expected:String?,original:String?){
            val result=request(JSONObject().put("action","retiredRestore").put("key",key.name).put("expected",expected?:JSONObject.NULL).put("original",original?:JSONObject.NULL))
            check(value(result,"value")==original){"Legacy restore readback mismatch"}
        }
        override fun read(key:TweaksPolicy.Key)=value(request(JSONObject().put("action","read").put("key",key.name)),"value")
        override fun writeChecked(key:TweaksPolicy.Key,expected:String?,desired:String?){
            val result=request(JSONObject().put("action","write").put("key",key.name).put("expected",expected?:JSONObject.NULL).put("desired",desired?:JSONObject.NULL))
            check(value(result,"value")==desired){"Settings readback mismatch"}
        }
    }
    private fun journal(feature:String)=TweaksJournal(react,feature)
    private fun enhancedState(backend:Backend):JSONObject{
        val row=try{backend.enhancedStatus()}catch(e:Exception){JSONObject().put("status","").put("capability",JSONObject.NULL).put("game",JSONObject.NULL).put("reason",e.message?:"Enhanced Touch unavailable")}
        if(rateOwner()==backend.name&&rateRecordMatchesDevice()&&row.optString("status")=="0")clearRate()
        val marker=rateOwner()
        val same=marker==backend.name&&rateRecordMatchesDevice()
        val supported=EnhancedTouchPolicy.supported(row.optInt("capability",-1))
        val status=row.optString("status")
        val noGame=row.has("game")&&!row.isNull("game")&&row.getString("game").isEmpty()
        return row.put("supported",supported).put("backup",marker!=null)
            .put("canEnable",supported&&noGame&&status=="0"&&marker==null)
            .put("canDisable",supported&&noGame&&status=="1"&&same)
            .put("backend",marker?:JSONObject.NULL).put("sameBackend",same)
            .put("canReset",marker!=null&&(!rateRecordMatchesDevice()||!supported||status !in setOf("0","1")))
    }
    private fun setEnhanced(backend:Backend,enabled:Boolean){
        foreground()
        val state=enhancedState(backend)
        if(enabled){
            check(state.getBoolean("canEnable")){"Enhanced Touch unavailable or external state active"}
            check(ratePrefs.edit().putString("backend",backend.name).putString("fingerprint",Build.FINGERPRINT).putInt("user",android.os.Process.myUid()/100000).commit()){"Could not save sampling recovery record"}
        }else{
            if(rateOwner()==null&&state.optString("status")=="0")return
            check(state.getBoolean("canDisable")){"Reconnect the original provider and close games before turning Enhanced Touch off"}
        }
        foreground()
        val result=backend.enhancedSet(enabled)
        check(result.optString("status")==if(enabled)"1" else "0"){"High-rate readback mismatch; recovery record retained"}
        if(!enabled)clearRate()
    }
    private fun decorate(backend:Backend):String{
        val result=backend.snapshot()
        val values=result.getJSONObject("values");val features=JSONObject()
        // Older connected Domain builds may not yet expose DPI. Keep other tweaks usable.
        if(!values.has("DPI")||!values.has("DPI_PHYSICAL")){
            values.put("DPI",JSONObject.NULL);values.put("DPI_PHYSICAL",JSONObject.NULL)
        }
        val vendor=TweaksPolicy.vendorDevice(Build.MANUFACTURER,Build.BRAND)
        for((feature,keys) in TweaksPolicy.features){
            val row=JSONObject()
            fun read(key:TweaksPolicy.Key):String?{require(values.has(key.name));return if(values.isNull(key.name))null else values.getString(key.name)}
            val invalid=keys.firstOrNull{(!vendor&&it.vendor)||!TweaksPolicy.baseline(it,read(it))}
            val densityUnavailable=feature=="dpi"&&values.isNull("DPI_PHYSICAL")
            row.put("supported",invalid==null&&!densityUnavailable)
            if(densityUnavailable)row.put("reason","Display density could not be read")
            if(invalid!=null){
                val reason=if(invalid.vendor&&!vendor)"Unsupported device vendor" else if(read(invalid)==null)"Required row is absent" else "Unexpected stored value"
                row.put("reason",reason+": "+invalid.table+"/"+invalid.row)
            }
            try{
                val store=journal(feature)
                val record=store.load()?.let{saved->
                    // Re-read through the provider before clearing; never write settings here.
                    if(!densityUnavailable&&saved.entries.all{read(it.key)==it.original}&&saved.entries.all{backend.read(it.key)==it.original}){
                        store.clear();null
                    }else saved
                }
                row.put("backup",record!=null).put("pending",record?.pending==true)
                row.put("external",!densityUnavailable&&record?.entries?.any{read(it.key)!=it.requested}==true)
                row.put("canReset",!densityUnavailable&&record?.let{saved->saved.entries.any{!TweaksTransaction.recoverable(it,read(it.key),saved.pending)}}==true)
            }catch(e:Exception){row.put("backup",true).put("pending",true).put("canReset",true).put("journalError",e.message?: "Backup unreadable")}
            features.put(feature,row)
        }
        val legacy=JSONObject()
        try{
            val record=journal(TweaksPolicy.LEGACY_TOUCH).load()
            legacy.put("backup",record!=null)
            if(record!=null){
                val actual=if(values.isNull("TOUCH"))null else values.getString("TOUCH")
                legacy.put("external",record.entries.any{!TweaksTransaction.recoverable(it,actual,record.pending)})
            }
        }catch(e:Exception){legacy.put("backup",true).put("journalError",e.message?:"Legacy backup unreadable")}
        val enhanced=enhancedState(backend)
        features.put("enhancedTouch",JSONObject().put("supported",enhanced.getBoolean("supported")).put("backup",enhanced.getBoolean("backup")))
        return result.put("daemon",backend.daemon).put("features",features).put("legacyTouch",legacy).put("retiredTouchBackup",retired.hasBackup()).put("retiredTouchCanReset",retired.hasBackup()&&retired.canReset(backend)).put("enhancedTouch",enhanced).toString()
    }
    @ReactMethod fun status(p:Promise)=submit(p){decorate(it)}
    @ReactMethod fun enhancedTouch(enabled:Boolean,p:Promise)=submit(p){backend->setEnhanced(backend,enabled);decorate(backend)}
    @ReactMethod fun apply(raw:String,p:Promise)=submit(p){backend->
        require(raw.length<=4096)
        val j=JSONObject(raw);val feature=j.getString("feature");require(feature!="icons"){"Icon hiding is retired; use Restore all to recover original settings"};val keys=TweaksPolicy.keys(feature)
        check(keys.none{it.vendor}||TweaksPolicy.vendorDevice(Build.MANUFACTURER,Build.BRAND)){"Unsupported vendor"}
        val store=journal(feature)
        if(feature=="dpi"){
            require(j.has("density")&&j.has("expected")&&j.length()==3)
            val desired=if(j.isNull("density"))null else j.getString("density")
            val expected=if(j.isNull("expected"))null else j.getString("expected")
            foreground()
            TweaksTransaction.applyDensity(backend,store,desired,expected)
            return@submit decorate(backend)
        }
        val desired=when(feature){
            "boost","brightness"->{
                if(!j.getBoolean("enabled")){
                    check(store.load()!=null){"No original backup; change this setting using the system UI"}
                    foreground()
                    check(TweaksTransaction.restore(backend,store)){"Settings changed externally or recovery incomplete"}
                    return@submit decorate(backend)
                }
                TweaksPolicy.toggle(feature,true)
            }
            "clock","rotation"->TweaksPolicy.toggle(feature,j.getBoolean("enabled"))
            "animation"->{val a=j.getJSONArray("values");require(a.length()==3);TweaksPolicy.animation(List(3){a.getString(it)})}
            "timeout"->TweaksPolicy.timeout(j.getString("ms"))
            else->error("Unknown feature")
        }
        foreground()
        TweaksTransaction.apply(backend,store,desired)
        decorate(backend)
    }
    @ReactMethod fun resetBackup(feature:String,p:Promise)=submit(p){backend->
        foreground()
        if(feature=="retiredTouch"){
            check(retired.canReset(backend)){"Restore the previous touch settings instead"}
            retired.archive(backend)
        }else if(feature=="enhancedTouch"){
            val state=enhancedState(backend)
            check(rateOwner()!=null&&(!rateRecordMatchesDevice()||!state.getBoolean("supported")||state.optString("status") !in setOf("0","1"))){"Restore Enhanced Touch instead"}
            val marker=android.util.AtomicFile(java.io.File(react.noBackupFilesDir,"enhanced-touch-recovery-"+java.util.UUID.randomUUID()+".json"))
            val bytes=JSONObject(ratePrefs.all).toString().toByteArray(Charsets.UTF_8)
            val out=marker.startWrite()
            try{out.write(bytes);marker.finishWrite(out)}catch(e:Exception){marker.failWrite(out);throw e}
            check(marker.readFully().contentEquals(bytes)){"Recovery archive verification failed"}
            clearRate()
        }else{
            val store=journal(feature)
            val loaded=runCatching{store.load()}
            if(loaded.isSuccess){
                val record=loaded.getOrNull()?:error("No backup to reset")
                check(record.entries.any{!TweaksTransaction.recoverable(it,backend.read(it.key),record.pending)}){"Restore original settings instead"}
            }
            store.archive()
        }
        decorate(backend)
    }
    @ReactMethod fun restore(feature:String,p:Promise)=submit(p){backend->
        foreground()
        if(feature=="retiredTouch"){
            check(retired.restoreAll(backend)){"Some legacy touch settings could not be restored; backups retained"}
            return@submit decorate(backend)
        }
        val requested=if(feature=="all")TweaksPolicy.features.keys.toList()+TweaksPolicy.LEGACY_TOUCH else listOf(feature)
        var complete=true
        if(feature=="all"&&rateOwner()!=null&&!runCatching{setEnhanced(backend,false)}.isSuccess)complete=false
        for(id in requested){
            if(!runCatching{TweaksTransaction.restore(backend,journal(id))}.getOrDefault(false))complete=false
        }
        if(feature=="all"&&!retired.restoreAll(backend))complete=false
        check(complete){"Some settings could not be restored; external changes were preserved"}
        decorate(backend)
    }
    override fun invalidate(){worker.shutdown();super.invalidate()}
}
