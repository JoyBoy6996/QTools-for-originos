package com.qtools.originos

import android.content.Context
import android.os.Build
import com.facebook.react.bridge.Promise
import com.facebook.react.bridge.ReactApplicationContext
import com.facebook.react.bridge.ReactContextBaseJavaModule
import com.facebook.react.bridge.ReactMethod
import com.facebook.react.common.LifecycleState
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executors

class TouchEngineModule(private val react:ReactApplicationContext):ReactContextBaseJavaModule(react){
    override fun getName()="QToolsTouchEngine"
    private val worker=Executors.newSingleThreadExecutor()
    private val access=ToolsAccess(react,TouchEngineService::class.java,"touch_engine"){ITouchEngineService.Stub.asInterface(it)}
    private val ratePrefs=react.getSharedPreferences("touch_engine_rate_v1",Context.MODE_PRIVATE)
    private fun foreground(){check(react.lifecycleState==LifecycleState.RESUMED&&currentActivity!=null){"Open Touch Engine in the foreground"}}
    private fun rateOwner()=ratePrefs.getString("backend",null)
    private fun markRate(backend:String){
        check(ratePrefs.edit().putString("backend",backend).putString("fingerprint",Build.FINGERPRINT).commit()){"Could not save sampling recovery record"}
    }
    private fun clearRate(){check(ratePrefs.edit().clear().commit()){"Could not clear sampling recovery record"}}
    private class Backend(val daemon:Boolean,private val send:(String)->String):TouchEngineTransaction.Settings{
        val name get()=if(daemon)"Domain" else "Shizuku"
        fun request(j:JSONObject)=JSONObject(send(j.toString()))
        fun action(action:String)=request(JSONObject().put("action",action))
        private fun value(j:JSONObject,k:String):String?{require(j.has(k));return if(j.isNull(k))null else j.getString(k)}
        override fun read(key:TouchEnginePolicy.Key)=value(request(JSONObject().put("action","read").put("key",key.name)),"value")
        override fun write(key:TouchEnginePolicy.Key,expected:String?,desired:String?){
            val result=request(JSONObject().put("action","write").put("key",key.name).put("expected",expected?:JSONObject.NULL).put("desired",desired?:JSONObject.NULL))
            check(value(result,"value")==desired){"Touch settings readback mismatch"}
        }
    }
    private fun submit(p:Promise,work:(Backend)->String){
        try{worker.execute{
            var held=false
            var result:String?=null
            var failure:Exception?=null
            try{
                foreground()
                DaemonProvider.beginGame();held=true
                val daemon=DaemonProvider.selected(react)
                val send:(String)->String=if(daemon){
                    val client=DaemonClient(react)
                    val invoke:(String)->String={raw->client.call("touch.exchange",JSONObject().put("raw",raw),timeoutOverrideMs=45000L)}
                    invoke
                }else{
                    val service=access.get()
                    val invoke:(String)->String={raw->service.exchange(raw)}
                    invoke
                }
                result=work(Backend(daemon,send))
            }catch(e:Exception){failure=e}
            finally{
                try{
                    // Keep a Shizuku session owner bound beyond its 60-second
                    // reset. Ordinary reads/edits still use the normal idle release.
                    try{access.idleAfter(if(rateOwner()=="Shizuku")90000L else 12000L)}
                    finally{if(held)DaemonProvider.endGame()}
                }catch(e:Exception){if(failure==null)failure=e}
            }
            val error=failure
            if(error!=null)p.reject("TOUCH_ENGINE",error)else p.resolve(result)
        }}catch(e:Exception){p.reject("TOUCH_ENGINE",e)}
    }
    private fun journal(key:TouchEnginePolicy.Key)=TouchEngineJournal(react,key)
    private fun decorate(backend:Backend,state:JSONObject=backend.action("status")):String{
        val values=state.getJSONObject("values")
        val features=JSONObject()
        for(key in TouchEnginePolicy.Key.entries){
            require(values.has(key.name))
            val actual=if(values.isNull(key.name))null else values.getString(key.name)
            val supported=state.getBoolean("vendor")&&TouchEnginePolicy.valid(key,actual)&&(key==TouchEnginePolicy.Key.TUNING||state.getBoolean("superSupport"))
            val row=JSONObject().put("supported",supported)
            if(!supported)row.put("reason",when{
                !state.getBoolean("vendor")->"Unsupported device vendor"
                key!=TouchEnginePolicy.Key.TUNING&&!state.getBoolean("superSupport")->"Super Touch capability missing"
                actual==null->"Initialize this setting in GameCube"
                else->"Incompatible stored profile; leave external settings unchanged"
            })
            try{
                val record=journal(key).load()
                row.put("backup",record!=null).put("pending",record?.pending==true)
                    .put("external",record!=null&&actual!=record.requested)
            }catch(e:Exception){row.put("backup",true).put("pending",true).put("journalError",e.message?:"Backup unreadable")}
            features.put(key.name,row)
        }
        val games=JSONArray()
        val raw=if(values.isNull("GAMES"))null else values.getString("GAMES")
        if(TouchEnginePolicy.valid(TouchEnginePolicy.Key.GAMES,raw)){
            for((pkg,enabled) in TouchEnginePolicy.games(raw)){
                @Suppress("DEPRECATION")
                val label=runCatching{react.packageManager.getApplicationInfo(pkg,0).loadLabel(react.packageManager).toString()}.getOrDefault(pkg)
                games.put(JSONObject().put("pkg",pkg).put("label",label).put("enabled",enabled))
            }
        }
        if(rateOwner()==backend.name&&state.getString("rateStatus")=="0"&&!state.getBoolean("owned"))clearRate()
        val marker=rateOwner()
        return state.put("daemon",backend.daemon).put("features",features).put("games",games)
            .put("ratePending",marker!=null).put("rateBackend",marker?:JSONObject.NULL)
            .put("rateFingerprintMatch",marker==null||ratePrefs.getString("fingerprint",null)==Build.FINGERPRINT).toString()
    }
    @ReactMethod fun status(p:Promise)=submit(p){decorate(it)}
    @ReactMethod fun apply(raw:String,p:Promise)=submit(p){backend->
        require(raw.length<=30000)
        val j=JSONObject(raw);require(j.has("expected"))
        val expected=if(j.isNull("expected"))null else j.getString("expected")
        val key:TouchEnginePolicy.Key
        val desired:String
        when(j.getString("action")){
            "default"->{require(j.length()==3);key=TouchEnginePolicy.Key.DEFAULT;desired=if(j.getBoolean("enabled"))"1" else "0"}
            "game"->{require(j.length()==4);key=TouchEnginePolicy.Key.GAMES;desired=TouchEnginePolicy.game(expected,j.getString("pkg"),j.getBoolean("enabled"))}
            "tune"->{require(j.length()==4);key=TouchEnginePolicy.Key.TUNING;desired=TouchEnginePolicy.tune(expected,j.getInt("field"),j.getInt("level"))}
            else->error("Unknown touch edit")
        }
        foreground()
        TouchEngineTransaction.apply(backend,journal(key),key,expected,desired)
        decorate(backend)
    }
    @ReactMethod fun restore(name:String,p:Promise)=submit(p){backend->
        foreground()
        val keys=if(name=="all")TouchEnginePolicy.Key.entries.toList()else listOf(TouchEnginePolicy.Key.valueOf(name))
        val failures=mutableListOf<String>()
        for(key in keys){
            try{foreground();TouchEngineTransaction.restore(backend,journal(key),key)}
            catch(e:Exception){failures.add(key.name+": "+(e.message?:"Recovery incomplete"))}
        }
        check(failures.isEmpty()){failures.joinToString("; ").take(500)}
        decorate(backend)
    }
    @ReactMethod fun rate(action:String,p:Promise)=submit(p){backend->
        foreground()
        val state=backend.action("status")
        when(action){
            "start"->{
                check(rateOwner()==null&&state.getString("rateStatus")=="0"&&!state.getBoolean("owned")){"Previous or external sampling session must be cleared"}
                check(TouchEnginePolicy.supported(state.optInt("capability",-1))){"Unsupported sampling capability"}
                check(state.getString("currentGame").isEmpty()){"Close running games before starting"}
                foreground();markRate(backend.name)
            }
            "stop"->{
                check(state.getBoolean("owned")){"No live session owned by this backend"}
                foreground()
            }
            "recover"->{
                check(rateOwner()==backend.name&&ratePrefs.getString("fingerprint",null)==Build.FINGERPRINT){"Use the original provider and firmware for recovery"}
                check(state.getString("currentGame").isEmpty()){"Close running games before recovery"}
                foreground()
            }
            else->error("Unknown sampling action")
        }
        decorate(backend,backend.action(action))
    }
    @ReactMethod fun policy(p:Promise)=submit(p){it.action("policy").toString()}
    override fun invalidate(){worker.shutdown();access.close();super.invalidate()}
}
