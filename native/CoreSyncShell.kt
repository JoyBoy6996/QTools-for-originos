package com.qtools.originos

import android.os.Build
import android.os.Process
import android.os.SystemClock
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** Typed provider-side operation. No caller-supplied opcodes, paths, handles,
 * shell strings, native duration or frequency numbers. */
internal class CoreSyncShell(private val owner:Int,private val provider:String):AutoCloseable {
    private val runner=DumpRunner(3500,65536)
    private fun cmd(vararg args:String)=runner.run(args.toList()).trim()
    private fun now()=SystemClock.elapsedRealtime()
    private fun uptime()=SystemClock.uptimeMillis()
    private fun boot()=File("/proc/sys/kernel/random/boot_id").readText().trim()
        .also{require(it.matches(Regex("[0-9a-f-]{36}"))){"Boot identity unavailable"}}
    private fun guard(){
        check(Process.myUid()==2000&&owner in 10000..99999&&provider in setOf("Domain","Shizuku")){"Owner shell required"}
        check(cmd("/system/bin/am","get-current-user")=="0"){"Android owner profile must be active"}
    }
    private fun serviceIdentity():String{
        check(Build.FINGERPRINT==CoreSyncPolicy.FINGERPRINT){"CoreSync is not validated for this firmware"}
        val descriptor=CoreSyncPolicy.SERVICE+": ["+CoreSyncPolicy.DESCRIPTOR+"]"
        check(cmd("/system/bin/service","list").lineSequence().any{it.trim().substringAfter('\t').trim()==descriptor||
                it.trim().replaceFirst(Regex("^\\d+\\s+"),"")==descriptor}){"Unsupported performance service"}
        val pid=CoreSyncPolicy.pid(cmd("/system/bin/dumpsys","--pid",CoreSyncPolicy.SERVICE))
            ?:error("Performance service identity unavailable")
        val stat=DaemonRecoveryPolicy.parseStat(File("/proc/$pid/stat").readText())
        check(stat.state!='Z'&&stat.started>0){"Performance service is not live"}
        return "$pid:${stat.started}"
    }
    private fun bounds(topology:Boolean=false):List<CoreSyncPolicy.Bounds>{
        return CoreSyncPolicy.resources.map{r->
            if(topology&&r.cpu){
                val actual=File(r.path,"related_cpus").readText().trim().split(Regex("\\s+")).joinToString(" ")
                check(actual==r.cores){"Unsupported CPU cluster topology"}
            }
            val min=CoreSyncPolicy.number(File(r.minFile).readText())
            val max=CoreSyncPolicy.number(File(r.maxFile).readText())
            // Some bus clients do not export a frequency table. The validated
            // vendor interface performs rounding; the cap is never exceeded.
            val steps=if(topology)runCatching{CoreSyncPolicy.steps(File(r.stepsFile).readText())}.getOrDefault(emptyList()) else emptyList()
            CoreSyncPolicy.Bounds(min,max,steps)
        }
    }
    private fun ints(j:JSONObject,key:String)=j.getJSONArray(key).let{a->List(a.length()){a.getInt(it)}}
    private fun current(j:JSONObject)=j.optJSONObject("session")
    private fun finish(j:JSONObject,s:JSONObject,status:String,message:String){
        val ended=System.currentTimeMillis()
        val elapsed=if(s.getString("boot")==boot())(now()-s.getLong("startElapsed")).coerceIn(0,CoreSyncPolicy.durationMs(s.getInt("minutes"))) else null
        val row=JSONObject().put("id",s.getString("id")).put("profile",s.getString("profile")).put("minutes",s.getInt("minutes"))
            .put("startedAt",s.getLong("startedAt")).put("endedAt",ended).put("elapsedMs",elapsed?:JSONObject.NULL)
            .put("handle",if(s.isNull("handle"))JSONObject.NULL else s.getInt("handle")).put("status",status).put("message",message)
        val prior=j.getJSONArray("history")
        j.put("history",JSONArray().apply{
            put(row)
            for(i in 0 until minOf(prior.length(),CoreSyncPolicy.MAX_HISTORY-1))put(prior.getJSONObject(i))
        }).put("session",JSONObject.NULL)
    }
    private fun mark(store:CoreSyncJournal,j:JSONObject,s:JSONObject,state:String,message:String){
        s.put("state",state).put("message",message);store.save(j)
    }
    private fun reconcile(store:CoreSyncJournal,j:JSONObject,thermal:Boolean=false){
        val s=current(j)?:return
        if(s.getString("boot")!=boot()){
            finish(j,s,"Interrupted","Device restarted");store.save(j);return
        }
        if(s.getString("fingerprint")!=Build.FINGERPRINT){
            if(s.getString("state")!="unknown")mark(store,j,s,"unknown","Firmware changed; restart to reset the session")
            return
        }
        val state=s.getString("state")
        if(state=="pending"||state=="stopping"){
            mark(store,j,s,"unknown","Prior operation was interrupted; no handle retry")
        }
        if(CoreSyncPolicy.expectedExpiryReached(uptime(),s.getLong("deadlineUptime"))){
            // Avoid releasing a potentially recycled handle after expiry.
            // No native handle-query API is verified; only corroborating floor
            // readback can clear the timed request. Otherwise block until reboot.
            val verified=runCatching{
                serviceIdentity()==s.getString("identity")&&CoreSyncPolicy.expiryEvidence(ints(s,"before"),ints(s,"targets"),bounds())
            }.getOrDefault(false)
            if(verified){
                val wasUnknown=s.getString("state")=="unknown"
                finish(j,s,if(wasUnknown)"Unknown" else "Expired","Expected native expiry; frequency floors corroborate recovery")
                store.save(j)
            }else if(s.getString("state")!="unknown"||s.optString("message")!="Expiry could not be verified; retry status or restart device"){
                mark(store,j,s,"unknown","Expiry could not be verified; retry status or restart device")
            }
            return
        }
        if(!CoreSyncPolicy.canRelease(now(),s.getLong("startElapsed"),s.getInt("minutes"))){
            if(s.getString("state")=="active")mark(store,j,s,"verifying","Waiting for native expiry")
            return
        }
        if(s.getString("state")=="active"){
            val same=runCatching{serviceIdentity()==s.getString("identity")}.getOrDefault(false)
            if(!same){mark(store,j,s,"unknown","Performance service changed or cannot be verified");return}
        }
        if(s.getString("state")=="active"&&thermal){
            // Runtime-only best-effort safety, never an activation precondition.
            val level=runCatching{CoreSyncPolicy.thermal(cmd("/system/bin/dumpsys","-t","2","thermalservice"))}.getOrNull()
            if(level!=null&&level>=3)stop(store,j,s,true)
        }
    }
    private fun start(store:CoreSyncJournal,j:JSONObject,p:CoreSyncPolicy.Profile,minutes:Int){
        check(current(j)==null){"An existing CoreSync session must end first"}
        val duration=CoreSyncPolicy.durationMs(minutes)
        val identity=serviceIdentity()
        val observed=bounds(true)
        val values=CoreSyncPolicy.targets(observed,p)
        guard()
        check(serviceIdentity()==identity){"Performance service changed during preparation"}
        val startElapsed=now();val startUptime=uptime()
        val s=JSONObject().put("id",UUID.randomUUID().toString()).put("boot",boot())
            .put("identity",identity).put("fingerprint",Build.FINGERPRINT).put("provider",provider)
            .put("state","pending").put("profile",p.name).put("minutes",minutes)
            .put("startedAt",System.currentTimeMillis()).put("startElapsed",startElapsed).put("startUptime",startUptime)
            .put("deadlineUptime",startUptime+duration+CoreSyncPolicy.EXPIRY_GRACE_MS)
            .put("before",JSONArray(observed.map{it.min})).put("targets",JSONArray(values)).put("handle",JSONObject.NULL)
        j.put("session",s);store.save(j) // before the only acquisition
        try{
            val handle=CoreSyncPolicy.handle(runner.run(CoreSyncPolicy.acquireArgs(minutes,values)))
            s.put("handle",handle).put("deadlineUptime",uptime()+duration+CoreSyncPolicy.EXPIRY_GRACE_MS)
            // Never retry a timed-out or ambiguous acquisition.
            mark(store,j,s,"active","")
        }catch(e:Exception){
            mark(store,j,s,"unknown","Acquisition could not be confirmed; wait for recovery or restart")
        }
    }
    private fun stop(store:CoreSyncJournal,j:JSONObject,s:JSONObject,thermal:Boolean=false){
        check(s.getString("state")=="active"&&!s.isNull("handle")){"Session cannot be released safely"}
        check(s.getString("provider")==provider){"Reconnect the original CoreSync provider"}
        if(!CoreSyncPolicy.canRelease(now(),s.getLong("startElapsed"),s.getInt("minutes"))){
            mark(store,j,s,"verifying","Waiting for native expiry");return
        }
        val same=runCatching{boot()==s.getString("boot")&&serviceIdentity()==s.getString("identity")}.getOrDefault(false)
        if(!same){mark(store,j,s,"unknown","Performance service identity changed or is unavailable");return}
        if(!CoreSyncPolicy.canRelease(now(),s.getLong("startElapsed"),s.getInt("minutes"))){
            mark(store,j,s,"verifying","Waiting for native expiry");return
        }
        mark(store,j,s,"stopping","")
        // Recheck after persistence: a recycled handle must never be released.
        if(!CoreSyncPolicy.canRelease(now(),s.getLong("startElapsed"),s.getInt("minutes"))){
            mark(store,j,s,"verifying","Waiting for native expiry");return
        }
        val released=runCatching{
            check(serviceIdentity()==s.getString("identity")){"Performance service changed"}
            check(CoreSyncPolicy.canRelease(now(),s.getLong("startElapsed"),s.getInt("minutes")))
            CoreSyncPolicy.released(runner.run(CoreSyncPolicy.releaseArgs(s.getInt("handle"))))
        }.getOrDefault(false)
        if(released){finish(j,s,if(thermal)"Thermal Stop" else "Stopped",if(thermal)"Severe thermal status" else "Native release confirmed");store.save(j)}
        else mark(store,j,s,"unknown","Release could not be confirmed; no blind retry")
    }
    private fun response(j:JSONObject,profile:CoreSyncPolicy.Profile,probe:Boolean):JSONObject{
        val s=current(j)
        val history=JSONArray()
        if(s!=null){
            val label=when(s.getString("state")){"active"->"Active";"pending"->"Activating";"stopping"->"Stopping";"verifying"->"Verifying";else->"Unknown"}
            history.put(JSONObject().put("id",s.getString("id")).put("profile",s.getString("profile")).put("minutes",s.getInt("minutes"))
                .put("startedAt",s.getLong("startedAt")).put("elapsedMs",(now()-s.getLong("startElapsed")).coerceIn(0,CoreSyncPolicy.durationMs(s.getInt("minutes"))))
                .put("handle",if(s.isNull("handle"))JSONObject.NULL else s.getInt("handle")).put("status",label).put("message",s.optString("message")))
        }
        val past=j.getJSONArray("history")
        for(i in 0 until past.length())history.put(past.getJSONObject(i))
        val result=JSONObject().put("uid",2000).put("provider",provider).put("state",s?.getString("state")?:"idle")
            .put("history",history)
        if(s!=null){
            val elapsed=(now()-s.getLong("startElapsed")).coerceAtLeast(0)
            return result.put("supported",true).put("sessionId",s.getString("id")).put("profile",s.getString("profile")).put("minutes",s.getInt("minutes"))
                .put("startedAt",s.getLong("startedAt")).put("remainingMs",(CoreSyncPolicy.durationMs(s.getInt("minutes"))-elapsed).coerceAtLeast(0))
                .put("targets",s.getJSONArray("targets")).put("handle",if(s.isNull("handle"))JSONObject.NULL else s.getInt("handle"))
                .put("ownerProvider",s.getString("provider")).put("message",s.optString("message"))
        }
        if(!probe)return result.put("supported",false)
        val check=runCatching{serviceIdentity();bounds(true)}
        val b=check.getOrNull()
        return if(b==null)result.put("supported",false).put("message",check.exceptionOrNull()?.message?:"Unsupported device")
        else result.put("supported",true).put("profile",profile.name).put("targets",JSONArray(CoreSyncPolicy.targets(b,profile)))
    }
    fun exchange(raw:String):String {
        require(raw.length<=1024);guard()
        val req=JSONObject(raw)
        val action=req.getString("action")
        val profile=if(req.has("profile"))CoreSyncPolicy.Profile.valueOf(req.getString("profile")) else CoreSyncPolicy.Profile.Medium
        return CoreSyncJournal(owner).use{store->
            val j=store.load();reconcile(store,j)
            var failure:String?=null
            when(action){
                "status"->require(req.length()==2&&req.has("profile"))
                "start"->{
                    require(req.length()==3&&req.has("profile")&&req.get("minutes") is Int)
                    val minutes=req.getInt("minutes")
                    CoreSyncPolicy.durationMs(minutes)
                    check(current(j)==null){"An existing CoreSync session must end first"}
                    try{start(store,j,profile,minutes)}
                    catch(e:Exception){
                        // Only a failure before the pending record was written
                        // is known not to have sent a native acquisition.
                        if(current(j)!=null)throw e
                        val message=(e.message?:"Activation failed").take(300)
                        val previous=j.getJSONArray("history")
                        val row=JSONObject().put("id",UUID.randomUUID().toString()).put("profile",profile.name).put("minutes",minutes)
                            .put("startedAt",System.currentTimeMillis()).put("endedAt",System.currentTimeMillis()).put("elapsedMs",0)
                            .put("handle",JSONObject.NULL).put("status","Failed").put("message",message)
                        j.put("history",JSONArray().apply{put(row);for(i in 0 until minOf(previous.length(),CoreSyncPolicy.MAX_HISTORY-1))put(previous.getJSONObject(i))})
                        store.save(j);failure=message
                    }
                }
                "stop"->{
                    require(req.length()==2&&req.getString("sessionId").matches(Regex("[0-9a-f-]{36}")))
                    current(j)?.let{s->
                        check(s.getString("id")==req.getString("sessionId")){"Session changed; refresh before stopping"}
                        stop(store,j,s)
                    }
                }
                "clearHistory"->{require(req.length()==1);j.put("history",JSONArray());store.save(j)}
                else->error("Unknown CoreSync operation")
            }
            response(j,profile,action!="clearHistory").apply{failure?.let{put("message",it)}}.toString()
        }
    }
    /** Provider watchdog: no renewal, no repeated acquisition and no UI polling dependency. */
    fun watchdog():Boolean {
        guard()
        return CoreSyncJournal(owner).use{store->
            val j=store.load()
            reconcile(store,j,thermal=true)
            current(j)?.let{it.getString("provider")==provider&&!CoreSyncPolicy.expectedExpiryReached(uptime(),it.getLong("deadlineUptime"))}==true
        }
    }
    override fun close(){runner.close()}
}
