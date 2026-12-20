package com.qtools.originos

import android.content.Context
import android.provider.Settings
import android.util.AtomicFile
import com.facebook.react.bridge.Promise
import com.facebook.react.bridge.ReactApplicationContext
import com.facebook.react.bridge.ReactContextBaseJavaModule
import com.facebook.react.bridge.ReactMethod
import com.facebook.react.common.LifecycleState
import org.json.JSONObject
import java.io.File
import java.io.FileNotFoundException
import java.util.concurrent.Executors

/** App-side interlock across UI and engine processes; the authoritative
 * single-session lock is the shared shell journal, not this marker. */
internal object CoreSyncProviderGuard {
    private fun file(c:Context)=AtomicFile(File(c.noBackupFilesDir,"coresync-provider-v1"))
    private fun boot(c:Context)=runCatching{Settings.Global.getInt(c.contentResolver,Settings.Global.BOOT_COUNT)}.getOrDefault(-1)
    fun mark(c:Context){
        val f=file(c);val out=f.startWrite()
        try{out.write(boot(c).toString().toByteArray());f.finishWrite(out)}
        catch(e:Exception){f.failWrite(out);throw e}
    }
    fun clear(c:Context){file(c).delete()}
    fun checkSwitch(c:Context){
        val f=file(c)
        val old=try{String(f.readFully()).toIntOrNull()}catch(_:FileNotFoundException){
            check(!f.baseFile.exists()&&!File(f.baseFile.path+".bak").exists()&&!File(f.baseFile.path+".new").exists()){"CoreSync recovery required"}
            return
        }
        val current=boot(c)
        if(old!=null&&old>=0&&current>=0&&old!=current){clear(c);return}
        error("Stop CoreSync or verify its expiry before switching access provider")
    }
}

class CoreSyncModule(private val react:ReactApplicationContext):ReactContextBaseJavaModule(react){
    override fun getName()="QToolsCoreSync"
    private val worker=Executors.newSingleThreadExecutor()
    private val access=ToolsAccess(react,CoreSyncService::class.java,"core_sync"){ICoreSyncService.Stub.asInterface(it)}
    private val cache=AtomicFile(File(react.noBackupFilesDir,"coresync-history-v1.json"))
    private fun foreground(){check(react.lifecycleState==LifecycleState.RESUMED&&currentActivity!=null){"Open CoreSync in the foreground"}}
    private fun saveCache(result:JSONObject){
        val history=JSONObject().put("history",result.getJSONArray("history"))
        val out=cache.startWrite()
        try{out.write(history.toString().toByteArray(Charsets.UTF_8));cache.finishWrite(out)}
        catch(e:Exception){cache.failWrite(out);throw e}
    }
    private fun submit(p:Promise,request:JSONObject){
        try{worker.execute{
            var held=false;var response:String?=null;var error:Exception?=null;var keep=false
            try{
                foreground()
                DaemonProvider.beginGame();held=true
                val daemon=DaemonProvider.selected(react)
                val action=request.getString("action")
                val send:(String)->String=if(daemon){
                    val client=DaemonClient(react)
                    val invoke:(String)->String={raw->client.call("coresync.exchange",JSONObject().put("raw",raw),timeoutOverrideMs=if(action=="test")60000L else 30000L)}
                    invoke
                }else{
                    val service=access.get()
                    val invoke:(String)->String={raw->service.exchange(raw)}
                    invoke
                }
                if(action=="start"||action=="test"){foreground();CoreSyncProviderGuard.mark(react)}
                val result=JSONObject(send(request.toString()))
                check(result.getInt("uid")==2000&&result.getString("provider")== (if(daemon)"Domain" else "Shizuku")){"CoreSync response identity mismatch"}
                if(result.getString("state")=="idle"&&result.optString("compatibility")!="recovery")CoreSyncProviderGuard.clear(react)
                else{CoreSyncProviderGuard.mark(react);keep=!daemon}
                // History caching is only for offline display, never recovery.
                runCatching{saveCache(result)}
                response=result.toString()
            }catch(e:Exception){error=e;keep=true}
            finally{try{try{if(!keep)access.idleAfter()}finally{if(held)DaemonProvider.endGame()}}catch(e:Exception){if(error==null)error=e}}
            val failure=error
            if(failure!=null)p.reject("CORE_SYNC",failure)else p.resolve(response)
        }}catch(e:Exception){p.reject("CORE_SYNC",e)}
    }
    @ReactMethod fun status(profile:String,p:Promise)=submit(p,JSONObject().put("action","status").put("profile",profile))
    @ReactMethod fun checkCompatibility(profile:String,p:Promise)=submit(p,JSONObject().put("action","test").put("profile",profile))
    @ReactMethod fun start(profile:String,minutes:Int,p:Promise)=submit(p,JSONObject().put("action","start").put("profile",profile).put("minutes",minutes))
    @ReactMethod fun stop(sessionId:String,p:Promise)=submit(p,JSONObject().put("action","stop").put("sessionId",sessionId))
    @ReactMethod fun clearHistory(p:Promise)=submit(p,JSONObject().put("action","clearHistory"))
    @ReactMethod fun cachedHistory(p:Promise){
        try{worker.execute{
            try{p.resolve(String(cache.readFully(),Charsets.UTF_8))}
            catch(_:FileNotFoundException){p.resolve("{\"history\":[]}")}
            catch(e:Exception){p.reject("CORE_SYNC",e)}
        }}catch(e:Exception){p.reject("CORE_SYNC",e)}
    }
    override fun invalidate(){worker.shutdown();access.close();super.invalidate()}
}
