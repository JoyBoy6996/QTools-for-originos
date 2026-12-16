package com.qtools.originos

import android.os.Process
import android.os.StatFs
import android.os.SystemClock
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** One owned ART command at a time, independent of daemon control locks. */
internal class AppCompilerEngine:AutoCloseable{
    private val worker=Executors.newSingleThreadExecutor{r->Thread(r,"qtools-art-job").apply{isDaemon=true}}
    private val control=Executors.newSingleThreadScheduledExecutor{r->Thread(r,"qtools-art-control").apply{isDaemon=true}}
    private val lock=Any()
    private class Job(val id:String,val pkg:String,val mode:String){
        val started=SystemClock.elapsedRealtime()
        var touched=started
        var state="queued"
        var artId:String?=null
        var cancel=false
        var sent=false
        var cancelAt=0L
        var launched=false
        var process:java.lang.Process?=null
        var detail=""
        var after:JSONObject?=null
        val rows=mutableListOf<String>()
    }
    private var job:Job?=null
    private var closed=false
    private var watchdog:java.util.concurrent.ScheduledFuture<*>?=null
    private fun run(vararg args:String)=DumpRunner(7000,256000).use{it.run(args.toList())}
    private fun owner(){check(Process.myUid()==2000&&run("/system/bin/am","get-current-user").trim()=="0"){"Owner shell required"}}
    private fun packageCheck(pkg:String){
        CompilerPolicy.args(pkg,"verify")
        require(!PackagePolicy.inherentlyProtected(pkg)&&pkg!="com.qtools.originos"&&pkg!="com.qtools"){"Protected package"}
        val target="package:"+pkg
        check(run("/system/bin/pm","list","packages","-3","--user","0",pkg).lineSequence().any{it.trim()==target}){"User application not installed"}
        check(run("/system/bin/pm","list","packages","-s","--user","0",pkg).lineSequence().none{it.trim()==target}){"System packages excluded"}
        check(run("/system/bin/pm","list","packages","-d","--user","0",pkg).lineSequence().none{it.trim()==target}){"Disabled package excluded"}
    }
    private fun safety():String?=CompilerPolicy.safety(runCatching{CompilerPolicy.battery(run("/system/bin/dumpsys","battery"))}.getOrNull(),runCatching{StatFs("/data").availableBytes}.getOrNull())
    fun capabilities():String{
        owner()
        return JSONObject().put("supported",CompilerPolicy.capabilities(run("/system/bin/pm","help"))).put("safety",safety()?:JSONObject.NULL).toString()
    }
    private fun inspectChecked(pkg:String):JSONObject{
        val statuses=CompilerPolicy.statuses(run("/system/bin/pm","art","dump",pkg))
        return JSONObject().put("pkg",pkg).put("statuses",JSONArray(statuses.map{JSONObject().put("abi",it.first).put("filter",it.second)})).put("available",statuses.isNotEmpty())
    }
    fun inspect(pkg:String):String{owner();packageCheck(pkg);return inspectChecked(pkg).toString()}
    private fun active(j:Job)=j.state=="queued"||j.state=="running"||j.state=="cancelling"
    fun busy()=synchronized(lock){job?.let{active(it)}==true}
    private fun snapshot(j:Job)=JSONObject().put("id",j.id).put("pkg",j.pkg).put("mode",j.mode)
        .put("state",j.state).put("artId",j.artId?:JSONObject.NULL).put("detail",j.detail)
        .put("elapsedMs",SystemClock.elapsedRealtime()-j.started).put("cancelRequested",j.cancel)
        .put("rows",JSONArray(j.rows)).put("after",j.after?:JSONObject.NULL).toString()
    fun start(id:String,pkg:String,mode:String):String{
        require(CompilerPolicy.validId(id));CompilerPolicy.args(pkg,mode)
        synchronized(lock){
            check(!closed)
            job?.let{
                if(it.id==id){require(it.pkg==pkg&&it.mode==mode);return snapshot(it)}
                check(!active(it)&&it.state!="unknown"){"Previous ART job active or outcome unknown"}
            }
            val j=Job(id,pkg,mode);job=j
            watchdog?.cancel(false)
            watchdog=control.scheduleWithFixedDelay({runCatching{watch()}},5,5,TimeUnit.SECONDS)
            worker.execute{execute(j)}
            return snapshot(j)
        }
    }
    fun poll(id:String):String=synchronized(lock){
        require(CompilerPolicy.validId(id))
        val j=job?.takeIf{it.id==id}?:return JSONObject().put("id",id).put("state","missing").toString()
        j.touched=SystemClock.elapsedRealtime();snapshot(j)
    }
    fun cancel(id:String):String=synchronized(lock){
        require(CompilerPolicy.validId(id))
        val j=job?.takeIf{it.id==id}?:return JSONObject().put("id",id).put("state","missing").toString()
        if(active(j))requestCancel(j,"Cancellation requested")
        snapshot(j)
    }
    private fun requestCancel(j:Job,reason:String){
        if(!j.cancel){j.cancel=true;j.cancelAt=SystemClock.elapsedRealtime();j.detail=reason;j.state="cancelling"}
        val id=j.artId
        if(id!=null&&!j.sent){
            j.sent=true
            control.execute{
                val result=runCatching{run("/system/bin/pm","art","cancel",id)}
                synchronized(lock){if(active(j)&&result.isFailure)j.detail="ART cancellation could not be confirmed"}
            }
        }
    }
    private fun watch(){
        val j=synchronized(lock){job?.takeIf{active(it)}}?:return
        val now=SystemClock.elapsedRealtime()
        val unsafe=if(j.mode=="reset")null else safety()
        synchronized(lock){
            if(!active(j))return
            if(now-j.touched>45000L||now-j.started>900000L||unsafe!=null)
                requestCancel(j,unsafe?:"Client or job deadline reached")
            // Shell destruction is NOT evidence of ART cancellation.
            if(j.cancel&&now-j.cancelAt>45000L&&j.launched)j.process?.destroy()
        }
    }
    private fun execute(j:Job){
        var final:String?=null
        var success=false
        try{
            owner();packageCheck(j.pkg)
            check(CompilerPolicy.capabilities(run("/system/bin/pm","help"))){"ART command set unsupported"}
            safety()?.let{error(it)}
            synchronized(lock){
                if(j.cancel||closed){j.state="cancelled";j.detail="Cancelled before dispatch";return}
                val p=ProcessBuilder(CompilerPolicy.args(j.pkg,j.mode)).redirectErrorStream(true).start()
                j.process=p;j.launched=true;j.state="running"
            }
            val p=synchronized(lock){checkNotNull(j.process)}
            p.inputStream.bufferedReader().use{reader->
                DumpRunner.readSelected(reader,256000){line->
                    synchronized(lock){
                        CompilerPolicy.jobId(line)?.let{id->
                            check(j.artId==null||j.artId==id){"Conflicting ART job IDs"}
                            j.artId=id
                            if(j.cancel)requestCancel(j,j.detail)
                        }
                        CompilerPolicy.finalStatus(line)?.let{value->check(final==null||final==value);final=value}
                        if(line.trim()=="Success")success=true
                        if(line.contains("DexContainerFileDexoptResult")&&j.rows.size<32)j.rows.add(line.take(4096))
                    }
                    null
                }
            }
            val exit=p.waitFor()
            val after=runCatching{inspectChecked(j.pkg)}.getOrNull()
            synchronized(lock){
                j.after=after
                j.state=when{
                    j.mode=="reset"&&exit==0&&success->"reset"
                    final=="CANCELLED"->"cancelled"
                    final=="FAILED"->"failed"
                    exit==0&&final=="PERFORMED"->"performed"
                    exit==0&&final=="SKIPPED"->"skipped"
                    else->"unknown"
                }
                j.detail=if(j.state=="unknown")"ART outcome unconfirmed; shell exit "+exit else "ART result: "+j.state
            }
        }catch(e:Exception){
            synchronized(lock){j.state=if(j.launched)"unknown" else if(j.cancel)"cancelled" else "failed";j.detail=(e.message?:"ART operation failed").take(300)}
        }finally{synchronized(lock){j.process?.destroy();j.process=null;if(job===j){watchdog?.cancel(false);watchdog=null}}}
    }
    override fun close(){
        synchronized(lock){closed=true;job?.takeIf{active(it)}?.let{requestCancel(it,"Provider closing")}}
        watchdog?.cancel(false);worker.shutdown();control.shutdown()
    }
}
