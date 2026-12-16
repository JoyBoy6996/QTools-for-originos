package com.qtools.originos

import android.content.Context
import android.content.pm.ApplicationInfo
import android.os.Process
import android.provider.Settings
import com.facebook.react.bridge.Promise
import com.facebook.react.bridge.ReactApplicationContext
import com.facebook.react.bridge.ReactContextBaseJavaModule
import com.facebook.react.bridge.ReactMethod
import com.facebook.react.common.LifecycleState
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class AppCompilerModule(private val react:ReactApplicationContext):ReactContextBaseJavaModule(react){
    override fun getName()="QToolsAppCompiler"
    private val worker=Executors.newSingleThreadExecutor()
    private val access=ToolsAccess(react,AppCompilerService::class.java,"app_compiler_v1"){IAppCompilerService.Stub.asInterface(it)}
    private val busy=AtomicBoolean(false)
    private val cancelled=AtomicBoolean(false)
    private val prefs=react.getSharedPreferences("qtools_app_compiler",Context.MODE_PRIVATE)
    @Volatile private var closed=false
    @Volatile private var current=""
    @Volatile private var note=""
    @Volatile private var completed=0
    @Volatile private var total=0
    private fun foreground()= !closed&&react.lifecycleState==LifecycleState.RESUMED&&currentActivity!=null
    private fun guard(){
        check(foreground()){"Open App Compiler in the foreground"}
        check(Process.myUid()/100000==0){"Owner profile required"}
        DaemonProvider.checkMonitorStart(react)
        check(!QpeProcess.call(react,"monitor.active").getBoolean("active")){"Stop FPS monitoring first"}
        check(!FrameEngineRuntime.config(react).enabled){"Stop Frame Engine first"}
    }
    private fun boot()=Settings.Global.getInt(react.contentResolver,"boot_count",-1)
    private fun pending():JSONObject?=prefs.getString("pending",null)?.let{JSONObject(it)}
    private fun history()=JSONArray(prefs.getString("history","[]")!!)
    private fun record(journal:JSONObject,result:JSONObject){
        val record=JSONObject(result.toString()).put("pkg",journal.getString("pkg")).put("mode",journal.getString("mode"))
            .put("version",journal.getString("version")).put("updated",journal.getLong("updated")).put("provider",journal.getString("provider"))
            .put("at",System.currentTimeMillis())
        val old=history();val next=JSONArray().put(record)
        for(i in 0 until minOf(99,old.length()))next.put(old.getJSONObject(i))
        val edit=prefs.edit().putString("history",next.toString()).remove("pending")
        check(edit.commit()){"Could not save compiler outcome"}
    }
    private fun terminal(s:String)=s in setOf("performed","skipped","failed","cancelled","reset")
    private fun app(pkg:String):JSONObject{
        CompilerPolicy.args(pkg,"verify")
        require(pkg!=react.packageName&&!PackagePolicy.inherentlyProtected(pkg)){"Protected package"}
        @Suppress("DEPRECATION")
        val p=react.packageManager.getPackageInfo(pkg,0)
        val a=checkNotNull(p.applicationInfo)
        require(a.enabled&&a.uid in 10000..19999&&(a.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP))==0){"Enabled user app required"}
        return JSONObject().put("pkg",pkg).put("label",a.loadLabel(react.packageManager).toString())
            .put("version",p.longVersionCode.toString()).put("updated",p.lastUpdateTime)
            .put("game",a.category==ApplicationInfo.CATEGORY_GAME)
    }
    private fun selected()=if(DaemonProvider.selected(react))"daemon" else "shizuku"
    private fun rpc(provider:String,op:String,args:JSONObject=JSONObject()):JSONObject{
        check(provider==selected()){"Selected provider changed; reselect original provider to recover"}
        val raw=if(provider=="daemon")DaemonClient(react).call("compiler."+op,args,60000L)else{
            val service=access.get()
            when(op){
                "capabilities"->service.capabilities()
                "inspect"->service.inspect(args.getString("pkg"))
                "start"->service.start(args.getString("id"),args.getString("pkg"),args.getString("mode"))
                "poll"->service.poll(args.getString("id"))
                "cancel"->service.cancel(args.getString("id"))
                else->error("Unsupported operation")
            }
        }
        return JSONObject(raw)
    }
    private fun launch(p:Promise,resetCancel:Boolean=false,work:()->String){
        if(closed||!busy.compareAndSet(false,true)){p.reject("BUSY","Compiler operation already active");return}
        if(resetCancel)cancelled.set(false)
        try{DaemonProvider.beginGame()}catch(e:Exception){busy.set(false);p.reject("BUSY",e);return}
        try{worker.execute{
            var result:String?=null;var failure:Exception?=null
            try{guard();result=work()}catch(e:Exception){failure=e;note=(e.message?:"Compiler error").take(300)}
            finally{try{access.idleAfter()}finally{try{DaemonProvider.endGame()}finally{busy.set(false)}}}
            if(failure!=null)p.reject("COMPILER",failure)else p.resolve(result)
        }}catch(e:Exception){DaemonProvider.endGame();busy.set(false);p.reject("COMPILER",e)}
    }
    @ReactMethod fun inventory(p:Promise){
        // No shell or privileged mutation; use a separate bounded local read only when idle.
        if(busy.get()||closed){p.reject("BUSY","Compiler active");return}
        try{worker.execute{
            try{
                @Suppress("DEPRECATION")
                val rows=react.packageManager.getInstalledApplications(0)
                    .filter{it.enabled&&it.uid in 10000..19999&&(it.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP))==0&&it.packageName!=react.packageName}
                    .mapNotNull{runCatching{app(it.packageName)}.getOrNull()}.sortedBy{it.getString("label").lowercase()}
                p.resolve(JSONArray(rows).toString())
            }catch(e:Exception){p.reject("COMPILER",e)}
        }}catch(e:Exception){p.reject("COMPILER",e)}
    }
    @ReactMethod fun state(p:Promise){
        try{p.resolve(JSONObject().put("busy",busy.get()).put("current",current).put("note",note)
            .put("completed",completed).put("total",total).put("pending",pending()?:JSONObject.NULL)
            .put("history",history()).toString())}catch(e:Exception){p.reject("COMPILER",e)}
    }
    @ReactMethod fun capabilities(p:Promise)=launch(p){rpc(selected(),"capabilities").put("provider",selected()).toString()}
    @ReactMethod fun inspect(pkg:String,p:Promise)=launch(p){app(pkg);rpc(selected(),"inspect",JSONObject().put("pkg",pkg)).toString()}
    @ReactMethod fun cancel(p:Promise){cancelled.set(true);p.resolve(true)}
    private fun await(journal:JSONObject,first:JSONObject):JSONObject{
        val provider=journal.getString("provider")
        val id=journal.getString("id")
        val arg=JSONObject().put("id",id)
        var result=first
        var requested=false
        while(result.optString("state") in setOf("queued","running","cancelling")){
            if((cancelled.get()||!foreground())&&!requested){
                requested=true;cancelled.set(true)
                result=rpc(provider,"cancel",arg)
            }else{
                Thread.sleep(700)
                result=rpc(provider,"poll",arg)
            }
            note=result.optString("detail",result.optString("state"))
        }
        return result
    }
    @ReactMethod fun start(raw:String,mode:String,consent:Boolean,p:Promise)=launch(p,true){
        check(consent){"Explicit consent required"}
        check(pending()==null){"Review the unfinished ART job first"}
        require(mode in CompilerPolicy.modes)
        val input=JSONArray(raw);require(input.length() in 1..50&&(mode!="reset"||input.length()==1))
        val packages=(0 until input.length()).map{input.getString(it)}.distinct()
        val reviewed=packages.map{app(it)}
        completed=0;total=packages.size;note=""
        val provider=selected()
        val caps=rpc(provider,"capabilities")
        check(caps.optBoolean("supported")){"ART command set unsupported"}
        check(caps.isNull("safety")){caps.optString("safety","Compilation safety check failed")}
        for((index,pkg) in packages.withIndex()){
            if(cancelled.get()||!foreground())break
            guard()
            val metadata=app(pkg)
            check(metadata.getString("version")==reviewed[index].getString("version")&&metadata.getLong("updated")==reviewed[index].getLong("updated")){"Application updated during review"}
            val id=UUID.randomUUID().toString()
            val journal=metadata.put("id",id).put("mode",mode).put("provider",provider).put("boot",boot())
            check(prefs.edit().putString("pending",journal.toString()).commit()){"Could not save ART job journal"}
            current=pkg;note="Starting ART job"
            val result=try{
                await(journal,rpc(provider,"start",JSONObject().put("id",id).put("pkg",pkg).put("mode",mode)))
            }catch(e:Exception){
                runCatching{rpc(provider,"cancel",JSONObject().put("id",id))}
                throw e
            }
            if(!terminal(result.optString("state"))){note="Outcome unknown; review pending job";break}
            record(journal,result);completed++
            if(result.optString("state") in setOf("cancelled","failed"))break
        }
        current=""
        JSONObject().put("completed",completed).put("total",total).put("pending",pending()?:JSONObject.NULL).toString()
    }
    @ReactMethod fun recover(p:Promise)=launch(p){
        val j=pending()?:return@launch "{}"
        val oldBoot=j.optInt("boot",-1);val newBoot=boot()
        if(oldBoot>=0&&newBoot>=0&&oldBoot!=newBoot){
            record(j,JSONObject().put("state","unknown").put("detail","Previous boot ended; compilation outcome unconfirmed"))
            return@launch "{}"
        }
        val provider=j.getString("provider");val arg=JSONObject().put("id",j.getString("id"))
        cancelled.set(true)
        val result=await(j,rpc(provider,"poll",arg))
        if(terminal(result.optString("state")))record(j,result)
        else note="Outcome unknown; reboot before starting a new compiler job"
        result.toString()
    }
    override fun invalidate(){
        closed=true;cancelled.set(true)
        try{worker.execute{access.close()}}catch(_:Exception){access.close()}
        worker.shutdown();super.invalidate()
    }
}
