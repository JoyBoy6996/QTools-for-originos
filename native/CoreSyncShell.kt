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
        val descriptor=CoreSyncPolicy.SERVICE+": ["+CoreSyncPolicy.DESCRIPTOR+"]"
        check(cmd("/system/bin/service","list").lineSequence().any{it.trim().substringAfter('\t').trim()==descriptor||
                it.trim().replaceFirst(Regex("^\\d+\\s+"),"")==descriptor}){"Unsupported performance service"}
        val pid=CoreSyncPolicy.pid(cmd("/system/bin/dumpsys","--pid",CoreSyncPolicy.SERVICE))
            ?:error("Performance service identity unavailable")
        val stat=DaemonRecoveryPolicy.parseStat(File("/proc/$pid/stat").readText())
        check(stat.state!='Z'&&stat.started>0){"Performance service is not live"}
        return "$pid:${stat.started}"
    }
    private fun bounds(map:List<CoreSyncPolicy.Resource>,topology:Boolean=false):List<CoreSyncPolicy.Bounds>{
        return map.map{r->
            if(topology&&r.cpu){
                val actual=File(r.path,"related_cpus").readText().trim().split(Regex("\\s+")).joinToString(" ")
                check(actual==r.cores){"Unsupported CPU cluster topology"}
            }
            val min=CoreSyncPolicy.number(File(r.minFile).readText())
            val max=CoreSyncPolicy.number(File(r.maxFile).readText())
            // Some bus clients do not export a frequency table. The validated
            // vendor interface performs rounding; the cap is never exceeded.
            val steps=if(topology)runCatching{
                val file=File(r.stepsFile)
                val actual=if(!r.cpu&&!file.exists())File(File(r.path).parentFile,"available_frequencies")else file
                CoreSyncPolicy.steps(actual.readText())
            }.getOrDefault(emptyList()) else emptyList()
            if(topology&&r.cpu)check(steps.isNotEmpty()){"CPU frequency table unavailable"}
            CoreSyncPolicy.Bounds(min,max,steps)
        }
    }
    private val platform by lazy{runCatching{cmd("/system/bin/getprop","ro.board.platform")}.getOrDefault("")}
    private val soc by lazy{runCatching{cmd("/system/bin/getprop","ro.soc.model")}.getOrDefault("")}
    private val deviceId by lazy{CoreSyncPolicy.deviceId(Build.MODEL,soc,platform)}
    private fun paths(a:JSONArray)=List(a.length()){a.getString(it)}
    private fun resourceMap(s:JSONObject):List<CoreSyncPolicy.Resource>{
        val fingerprint=s.getString("fingerprint")
        val ids=s.optJSONArray("resourceIds")?.let(::paths)?:CoreSyncPolicy.resources.map{it.path}
        return CoreSyncPolicy.resolveRecord(s.optString("deviceId").takeIf{it.isNotBlank()},fingerprint,ids)
    }
    private fun discovered():JSONArray{
        val rows=JSONArray()
        val cpu=File("/sys/devices/system/cpu/cpufreq")
        cpu.listFiles()?.filter{it.name.matches(Regex("policy[0-9]{1,3}"))}?.sortedBy{it.name.removePrefix("policy").toInt()}?.take(16)?.forEach{p->
            runCatching{
                val cores=File(p,"related_cpus").readText().trim().split(Regex("\\s+")).map{it.toInt()}
                require(cores.isNotEmpty()&&cores.size<=64&&cores.all{it in 0..255})
                val label=if(cores.size==1)"CPU "+cores.first() else if(cores== (cores.first()..cores.last()).toList())"CPU "+cores.first()+"–"+cores.last() else "CPU "+cores.joinToString(",")
                rows.put(JSONObject().put("id",p.path).put("name",label).put("cpu",true))
            }
        }
        val bus=File("/sys/devices/system/cpu/bus_dcvs")
        bus.listFiles()?.filter{it.name in setOf("DDR","LLCC","L3")}?.sortedBy{it.name}?.forEach{group->
            group.listFiles()?.sortedBy{it.name}?.take(24)?.forEach{p->
                if(File(p,"min_freq").isFile&&File(p,"max_freq").isFile){
                    val r=CoreSyncPolicy.candidates(deviceId).firstOrNull{it.path==p.path}
                    rows.put(JSONObject().put("id",p.path).put("name",r?.name?:group.name+" "+p.name.substringAfterLast(':')).put("cpu",false))
                }
            }
        }
        return rows
    }
    private fun configKey():String{
        val md=java.security.MessageDigest.getInstance("SHA-256")
        for(path in listOf("/vendor/etc/perf/commonresourceconfigs.xml","/vendor/etc/perf/targetresourceconfigs.xml","/vendor/etc/perf/targetconfig.xml","/vendor/etc/vperf/platform.xml","/vendor/etc/vperf/vperfmaps.xml")){
            md.update(path.toByteArray())
            val f=File(path)
            if(!f.isFile)continue
            f.inputStream().use{input->
                val b=ByteArray(8192);var total=0
                while(true){val n=input.read(b);if(n<0)break;total+=n;require(total<=2_000_000){"Performance configuration too large"};md.update(b,0,n)}
            }
        }
        return md.digest().joinToString(""){"%02x".format(it.toInt() and 255)}
    }
    private fun candidates():List<CoreSyncPolicy.Resource>{
        val expected=CoreSyncPolicy.candidates(deviceId)
        if(expected.isEmpty())return emptyList()
        val actual=File("/sys/devices/system/cpu/cpufreq").listFiles()?.filter{it.name.matches(Regex("policy[0-9]{1,3}"))}?.map{it.path}?.toSet()
        check(actual==expected.filter{it.cpu}.map{it.path}.toSet()){"CPU topology changed; compatibility check required"}
        return expected.filter{r->runCatching{bounds(listOf(r),true);true}.getOrDefault(false)}
    }
    private fun verified(j:JSONObject,identity:String):List<CoreSyncPolicy.Resource>{
        val cache=j.optJSONObject("compatibility")?:return emptyList()
        if(cache.optString("deviceId")!=deviceId||cache.optString("fingerprint")!=Build.FINGERPRINT||cache.optString("boot")!=boot()||cache.optString("identity")!=identity||cache.optString("config")!=configKey())return emptyList()
        val ids=cache.optJSONArray("resourceIds")?.let(::paths)?:return emptyList()
        if(ids.isEmpty())return emptyList()
        val map=CoreSyncPolicy.resolveRecord(deviceId,Build.FINGERPRINT,ids)
        return map.takeIf{candidates().containsAll(it)}?:emptyList()
    }
    private fun test(store:CoreSyncJournal,j:JSONObject){
        check(current(j)==null&&j.optJSONObject("probe")==null){"Resolve the existing request first"}
        val identity=serviceIdentity(); val config=configKey()
        val map=candidates()
        check(map.isNotEmpty()&&map.size==CoreSyncPolicy.candidates(deviceId).size){"Required hardware resources unavailable; check compatibility"}
        val observed=bounds(map,true)
        val choices=map.indices.mapNotNull{i->CoreSyncPolicy.testTarget(map[i],observed[i])?.let{i to it}}
        check(choices.isNotEmpty()){"No observable frequency raise; retry while the device is idle"}
        val chosen=choices.map{map[it.first]};val before=choices.map{observed[it.first].min};val values=choices.map{it.second}
        guard();check(serviceIdentity()==identity&&configKey()==config){"Performance service changed"}
        // Journal before acquisition; any interrupted/ambiguous probe blocks new locks until reboot.
        val probe=JSONObject().put("boot",boot()).put("identity",identity).put("startedAt",System.currentTimeMillis())
        j.put("probe",probe).remove("compatibility");store.save(j)
        val handle=CoreSyncPolicy.handle(runner.run(CoreSyncPolicy.acquireArgs(chosen,CoreSyncPolicy.TEST_MS,values)))
        probe.put("handle",handle);store.save(j)
        val acquired=uptime()
        Thread.sleep(1_000)
        val active=bounds(chosen)
        val responsive=CoreSyncPolicy.responsive(before,values,active).toSet()
        Thread.sleep(2_000)
        val sustained=responsive.intersect(CoreSyncPolicy.responsive(before,values,bounds(chosen)).toSet())
        // Never release a potentially expired/recycled handle. Native duration is the cleanup.
        val expiry=acquired+CoreSyncPolicy.TEST_MS
        while(uptime()<expiry)Thread.sleep(minOf(500L,expiry-uptime()).coerceAtLeast(1L))
        Thread.sleep(3_000)
        val deadline=uptime()+8_000
        var recovered=CoreSyncPolicy.recovered(before,bounds(chosen))
        while(!recovered&&uptime()<deadline){Thread.sleep(1_000);recovered=CoreSyncPolicy.recovered(before,bounds(chosen))}
        check(serviceIdentity()==identity&&configKey()==config&&recovered){"Test expiry uncertain; restart device before testing again"}
        j.remove("probe")
        j.put("compatibility",JSONObject().put("deviceId",deviceId).put("fingerprint",Build.FINGERPRINT).put("boot",boot()).put("identity",identity).put("config",config)
            .put("testedAt",System.currentTimeMillis()).put("resourceIds",JSONArray(sustained.map{chosen[it].path})))
        store.save(j)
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
    private fun reconcile(store:CoreSyncJournal,j:JSONObject){
        val s=current(j)?:return
        if(s.getString("boot")!=boot()){
            finish(j,s,"Interrupted","Device restarted");store.save(j);return
        }
        // OTA revisions are not session ownership. Keep boot and native service
        // identity checks, and additionally reject a different device identity.
        if(!DeviceCompatibility.sameDevice(s.getString("fingerprint"),Build.FINGERPRINT)){
            if(s.getString("state")!="unknown")mark(store,j,s,"unknown","Session belongs to a different device; restart to recover")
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
                serviceIdentity()==s.getString("identity")&&CoreSyncPolicy.expiryEvidence(ints(s,"before"),ints(s,"targets"),bounds(resourceMap(s)))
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
    }
    private fun start(store:CoreSyncJournal,j:JSONObject,p:CoreSyncPolicy.Profile,minutes:Int):String?{
        check(current(j)==null){"An existing CoreSync session must end first"}
        val duration=CoreSyncPolicy.durationMs(minutes)
        val identity=serviceIdentity()
        check(j.optJSONObject("probe")==null){"Compatibility recovery required"}
        val map=verified(j,identity)
        check(map.isNotEmpty()&&map.size==CoreSyncPolicy.candidates(deviceId).size){"Complete compatibility check for every resource first"}
        val observed=bounds(map,true)
        val values=CoreSyncPolicy.targets(map,observed)
        check(values.indices.any{values[it]>observed[it].min}){"No observable frequency raise; retry while idle"}
        guard()
        check(serviceIdentity()==identity&&verified(j,identity)==map){"Performance service or mapping changed during preparation"}
        val startElapsed=now();val startUptime=uptime()
        val s=JSONObject().put("id",UUID.randomUUID().toString()).put("boot",boot())
            .put("identity",identity).put("deviceId",deviceId).put("fingerprint",Build.FINGERPRINT).put("provider",provider)
            .put("state","pending").put("profile",p.name).put("minutes",minutes)
            .put("startedAt",System.currentTimeMillis()).put("startElapsed",startElapsed).put("startUptime",startUptime)
            .put("deadlineUptime",startUptime+duration+CoreSyncPolicy.EXPIRY_GRACE_MS)
            .put("resourceIds",JSONArray(map.map{it.path})).put("before",JSONArray(observed.map{it.min})).put("targets",JSONArray(values)).put("handle",JSONObject.NULL)
        j.put("session",s);store.save(j) // before the only acquisition
        try{
            val handle=CoreSyncPolicy.handle(runner.run(CoreSyncPolicy.acquireArgs(map,duration,values)))
            s.put("handle",handle).put("deadlineUptime",uptime()+duration+CoreSyncPolicy.EXPIRY_GRACE_MS)
            // Persist the acquired handle before readback. Never retry acquisition.
            store.save(j)
            Thread.sleep(700)
            val observedLocks=runCatching{serviceIdentity()==identity&&CoreSyncPolicy.locksObserved(values,bounds(map))}.getOrDefault(false)
            mark(store,j,s,"active",if(observedLocks)"" else "Maximum frequency response not verified")
            if(!observedLocks){
                stop(store,j,s)
                if(current(j)==null)return "Maximum frequency response not verified; request released"
            }
        }catch(e:Exception){
            if(current(j)!=null)mark(store,j,s,"unknown","Acquisition could not be confirmed; wait for recovery or restart") else throw e
        }
        return null
    }
    private fun stop(store:CoreSyncJournal,j:JSONObject,s:JSONObject){
        check(s.getString("state")=="active"&&!s.isNull("handle")){"Session cannot be released safely"}
        check(s.getString("provider")==provider||s.getString("provider")=="Shizuku"&&provider=="Domain"){"Reconnect the original CoreSync provider"}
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
        if(released){
            val restored=runCatching{
                val deadline=uptime()+4000
                var ok=CoreSyncPolicy.recovered(ints(s,"before"),bounds(resourceMap(s)))
                while(!ok&&uptime()<deadline){Thread.sleep(250);ok=CoreSyncPolicy.recovered(ints(s,"before"),bounds(resourceMap(s)))}
                ok
            }.getOrDefault(false)
            if(restored){finish(j,s,"Stopped","Native release and frequency restoration verified");store.save(j)}
            else mark(store,j,s,"unknown","Native release confirmed; frequency restoration not verified. Wait for recovery or restart.")
        }
        else mark(store,j,s,"unknown","Release could not be confirmed; no blind retry")
    }
    private fun resourceRows(map:List<CoreSyncPolicy.Resource>)=JSONArray(map.map{r->
        JSONObject().put("id",r.path).put("name",r.name).put("cpu",r.cpu)
    })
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
            .put("history",history).put("discovered",discovered())
            .put("device",JSONObject().put("model",Build.MODEL).put("soc",soc).put("platform",platform).put("name",when(deviceId){"neo10"->"iQOO Neo 10";"iqoo15"->"iQOO 15";else->Build.MODEL}).put("recognized",deviceId!=null).put("expectedResources",CoreSyncPolicy.candidates(deviceId).size).put("sdk",Build.VERSION.SDK_INT))
        if(s!=null){
            val elapsed=(now()-s.getLong("startElapsed")).coerceAtLeast(0)
            return result.put("supported",true).put("sessionId",s.getString("id")).put("profile",s.getString("profile")).put("minutes",s.getInt("minutes"))
                .put("startedAt",s.getLong("startedAt")).put("remainingMs",(CoreSyncPolicy.durationMs(s.getInt("minutes"))-elapsed).coerceAtLeast(0))
                .put("resources",resourceRows(resourceMap(s))).put("targets",s.getJSONArray("targets")).put("handle",if(s.isNull("handle"))JSONObject.NULL else s.getInt("handle"))
                .put("ownerProvider",s.getString("provider")).put("message",s.optString("message"))
        }
        if(!probe)return result.put("supported",false)
        if(j.optJSONObject("probe")!=null)return result.put("supported",false).put("compatibility","recovery").put("message","Compatibility test outcome uncertain; restart the device")
        val check=runCatching{
            val identity=serviceIdentity()
            val eligible=candidates()
            val map=verified(j,identity)
            Triple(eligible,map,if(map.isEmpty())emptyList<Int>()else CoreSyncPolicy.targets(map,bounds(map,true)))
        }
        val v=check.getOrNull()?:return result.put("supported",false).put("compatibility",if(deviceId==null)"unsupported" else "inconclusive").put("canTest",deviceId!=null).put("message",check.exceptionOrNull()?.message?:"Unsupported device")
        val (eligible,map,values)=v
        if(eligible.isEmpty())return result.put("supported",false).put("compatibility",if(deviceId==null)"unsupported" else "inconclusive").put("canTest",deviceId!=null).put("message",if(deviceId==null)"Unsupported device" else "Required hardware mappings unavailable; recheck compatibility")
        if(map.isEmpty()){
            val c=j.optJSONObject("compatibility")
            val inconclusive=c!=null&&c.optString("deviceId")==deviceId&&c.optString("fingerprint")==Build.FINGERPRINT&&c.optString("boot")==boot()&&c.optJSONArray("resourceIds")?.length()==0
            return result.put("supported",false).put("compatibility",if(inconclusive)"inconclusive" else "unchecked").put("canTest",true)
                .put("message",if(inconclusive)"No resource demonstrated a verified frequency raise" else "Run the 10-second compatibility check")
        }
        val discoveredCpu=result.getJSONArray("discovered").let{a->(0 until a.length()).count{a.getJSONObject(it).getBoolean("cpu")}}
        val full=map.size==eligible.size&&eligible.size==CoreSyncPolicy.candidates(deviceId).size&&map.count{it.cpu}==discoveredCpu
        return result.put("supported",full).put("compatibility",if(full)"supported" else "partial").put("canTest",true)
            .put("profile",profile.name).put("resources",resourceRows(map)).put("targets",JSONArray(values))
            .put("message",if(full)"Compatibility verified" else "Not all required resources verified. Retry compatibility while idle.")
    }
    fun exchange(raw:String):String {
        require(raw.length<=1024);guard()
        val req=JSONObject(raw)
        val action=req.getString("action")
        val profile=if(req.has("profile"))CoreSyncPolicy.Profile.valueOf(req.getString("profile")) else CoreSyncPolicy.Profile.Max
        return CoreSyncJournal(owner).use{store->
            val j=store.load();reconcile(store,j)
            if(j.optJSONObject("probe")?.optString("boot")?.let{it!=boot()}==true){j.remove("probe");store.save(j)}
            var failure:String?=null
            when(action){
                "status"->require(req.length()==2&&req.has("profile"))
                "test"->{
                    require(req.length()==2&&req.has("profile")&&profile==CoreSyncPolicy.Profile.Max)
                    try{test(store,j)}catch(e:Exception){failure=(e.message?:"Compatibility test failed").take(300)}
                }
                "start"->{
                    require(req.length()==3&&req.has("profile")&&profile==CoreSyncPolicy.Profile.Max&&req.get("minutes") is Int)
                    val minutes=req.getInt("minutes")
                    CoreSyncPolicy.durationMs(minutes)
                    check(current(j)==null){"An existing CoreSync session must end first"}
                    try{failure=start(store,j,profile,minutes)}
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
            response(j,CoreSyncPolicy.Profile.Max,true).apply{failure?.let{put("message",it)}}.toString()
        }
    }
    /** Provider watchdog: no renewal, no repeated acquisition and no UI polling dependency. */
    fun watchdog():Boolean {
        guard()
        return CoreSyncJournal(owner).use{store->
            val j=store.load()
            reconcile(store,j)
            current(j)?.let{it.getString("provider")==provider&&!CoreSyncPolicy.expectedExpiryReached(uptime(),it.getLong("deadlineUptime"))}==true
        }
    }
    override fun close(){runner.close()}
}
