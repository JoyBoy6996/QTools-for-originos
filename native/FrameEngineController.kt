package com.qtools.originos

import android.os.Process
import android.os.SystemClock
import android.system.Os
import android.system.OsConstants
import android.system.ErrnoException
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Single shell worker; heartbeat is a short lease, not a privileged write endpoint. */
internal class FrameEngineController(private val owner:Int):AutoCloseable {
    private data class Desired(val config:FrameEngineConfig,val interactive:Boolean,val until:Long,val epoch:Long)
    private data class Target(val pkg:String,val pid:Int,val started:Long)
    private data class Active(val profile:FrameEnginePolicy.Profile,val target:Target)
    private val runner=DumpRunner(1800,8192)
    private val settings=FrameEngineSettings()
    private val worker=Executors.newSingleThreadScheduledExecutor{r->Thread(r,"qtools-frame-engine").apply{isDaemon=true}}
    @Volatile private var desired=Desired(FrameEngineConfig(),false,0,0)
    @Volatile private var closed=false
    @Volatile private var published=0L to JSONObject().put("state","idle").put("settled",false).toString()
    private var runningEpoch=0L
    private var journal:FrameEngineJournal?=null
    private var active:Active?=null
    private var heat=false
    private var temp:Int?=null
    private var tempAt=0L
    private var nextAttempt=0L
    private var failed:Active?=null
    private var failures=0
    private var lastConfig:FrameEngineConfig?=null
    private var readbackAt=0L
    private var slowReadbackAt=0L
    private var repairs=0L
    private var lastFailure=""
    private var repairRetryAt=0L
    private var readback=JSONObject()
    private var lastRequest=JSONObject()
    private var stoppedEpoch=-1L
    private var idleProbeAt=0L
    init{
        check(Process.myUid()==2000)
        worker.scheduleWithFixedDelay({tick()},0,500,TimeUnit.MILLISECONDS)
    }
    @Synchronized fun heartbeat(raw:String,interactive:Boolean):String{
        check(!closed)
        val cfg=FrameEngineConfig.parse(raw)
        val old=desired
        val epoch=if(old.config==cfg&&old.interactive==interactive&&now()<old.until)old.epoch else old.epoch+1
        desired=Desired(cfg,interactive,now()+20000,epoch)
        val reply=published
        return if(reply.first==epoch)reply.second else JSONObject().put("state","waiting").put("message","Applying configuration").put("settled",false).toString()
    }
    private fun now()=SystemClock.elapsedRealtime()
    private fun leased(d:Desired)=!closed&&now()<d.until
    private fun cmd(vararg a:String)=runner.run(a.toList()).trim()
    private fun activeUser()=cmd("/system/bin/am","get-current-user")=="0"
    private fun foreground():String?{
        val rows=runner.select(listOf("/system/bin/dumpsys","-t","1","activity","activities")){line->
            line.takeIf{it.contains("topResumedActivity")||it.contains("mResumedActivity")||it.contains("ResumedActivity")}
        }
        val top=rows.lineSequence().filter{it.contains("topResumedActivity")}.toList()
        val pkg=ForegroundParser.packageName(if(top.isNotEmpty())top.joinToString("\n") else rows)?:return null
        val candidates=if(top.isNotEmpty())top else rows.lineSequence().filter{it.contains("ResumedActivity")}.toList()
        // Fail closed for secondary users/displays and ambiguous resumed records.
        val match=candidates.filter{it.contains(" u0 "+pkg+"/")&&!Regex("""\bd[1-9][0-9]*\b""").containsMatchIn(it)}
        return pkg.takeIf{match.isNotEmpty()&&match.size==candidates.size}
    }
    private fun eligiblePackage(pkg:String):Boolean{
        if(!FrameEnginePolicy.validPackage(pkg)||pkg=="com.qtools"+".originos")return false
        val third=cmd("/system/bin/pm","list","packages","-3","-e","--user","0",pkg)
        return third.lineSequence().any{it=="package:"+pkg}
    }
    // Signal zero is a non-mutating kernel existence probe. EPERM and any
    // other uncertain result mean the PID is not safe to reclaim.
    private fun pidAbsent(pid:Int):Boolean=try{
        Os.kill(pid,0);false
    }catch(e:ErrnoException){e.errno==OsConstants.ESRCH}
    catch(_:Exception){false}
    private fun identity(pkg:String):Target?{
        val pid=runCatching{cmd("/system/bin/pidof",pkg).toIntOrNull()}.getOrNull()?.takeIf{it>1}?:return null
        return try{
            val name=File("/proc/$pid/cmdline").inputStream().use{input->val b=ByteArray(512);val n=input.read(b);b.copyOf(n.coerceAtLeast(0))}
                .takeWhile{it!=0.toByte()}.toByteArray().toString(Charsets.UTF_8)
            if(name!=pkg)return null
            val stat=DaemonRecoveryPolicy.parseStat(File("/proc/$pid/stat").readText())
            if(stat.state=='Z'||stat.started<=0)null else Target(pkg,pid,stat.started)
        }catch(_:Exception){null}
    }
    // Keep an existing selected process through a System UI interruption.
    // Ordinary app switches retain QTools foreground scoping.
    private fun matchesForeground(pkg:String?,target:String)=pkg==target||
        (active?.target?.pkg==target&&pkg=="com.android.systemui")
    private fun stillEligible(d:Desired,t:Target):Boolean{
        val live=desired
        if(!leased(live)||live.epoch!=d.epoch||live.config!=d.config||!live.interactive)return false
        if(!activeUser()||!matchesForeground(foreground(),t.pkg)||identity(t.pkg)!=t)return false
        val after=desired
        return leased(after)&&after.epoch==d.epoch&&after.interactive
    }
    private fun temperature():Int?{
        val direct=runCatching{File("/sys/class/power_supply/battery/temp").readText().trim().toInt()}.getOrNull()
        val value=direct?:runCatching{Regex("""(?m)^\s*temperature:\s*(-?\d+)\s*$""")
            .find(cmd("/system/bin/dumpsys","-t","1","battery"))?.groupValues?.get(1)?.toIntOrNull()}.getOrNull()
        return value?.takeIf{it in -200..800}
    }
    private fun publish(state:String,message:String="",settled:Boolean=false,target:Target?=active?.target){
        published=runningEpoch to JSONObject().put("state",state).put("message",message.take(300)).put("settled",settled)
            .put("package",target?.pkg?:JSONObject.NULL).put("pid",target?.pid?:JSONObject.NULL)
            .put("temperature",temp?:JSONObject.NULL).put("thermalPaused",heat)
            .put("transport",settings.lastWriteTransport).put("requests",readback).put("lastRequest",lastRequest)
            .put("repairs",repairs).put("lastFailure",lastFailure).put("outputVerified",false).toString()
    }
    private fun cleanup():FrameEngineTransaction.Recovery{
        active=null;readback=JSONObject();readbackAt=0;slowReadbackAt=0;repairRetryAt=0
        return journal?.let{FrameEngineTransaction.recover(settings,it)}?:FrameEngineTransaction.Recovery.NONE
    }
    private fun release(){journal?.close();journal=null}
    private fun recoverAndRelease(state:String){
        val r=cleanup()
        if(r==FrameEngineTransaction.Recovery.PENDING){publish("recovery","Settings restoration pending");return}
        release();if(state=="stopped")stoppedEpoch=runningEpoch
        publish(state,if(r==FrameEngineTransaction.Recovery.EXTERNAL_CHANGE)"External changes preserved" else "",true)
    }
    private fun tick(){
        val d=desired;runningEpoch=d.epoch
        try{step(d)}
        catch(e:Exception){fault(e.message?:e.javaClass.simpleName)}
        catch(e:LinkageError){fault("Platform API unavailable")}
    }
    private fun fault(message:String){
        val r=cleanup()
        nextAttempt=now()+10000
        publish(if(r==FrameEngineTransaction.Recovery.PENDING)"recovery" else "error",message)
    }
    private fun step(d:Desired){
        if(journal==null){
            // A fresh service must also recover after process death, even when disabled.
            if(d.until==0L){publish("idle",settled=true);return}
            if(!leased(d)){publish("lease_expired",settled=true);return}
            if(!d.config.enabled&&stoppedEpoch==d.epoch)return
            if(now()<nextAttempt)return
            try{journal=FrameEngineJournal(owner)}
            catch(e:Exception){nextAttempt=now()+3000;publish("waiting",e.message?:"Journal lock unavailable");return}
            val r=cleanup()
            if(r==FrameEngineTransaction.Recovery.PENDING){publish("recovery","Previous request recovery pending");return}
        }
        if(!leased(d)||!d.config.enabled){
            recoverAndRelease(if(d.config.enabled)"lease_expired" else "stopped");return
        }
        if(lastConfig!=d.config){failed=null;failures=0;nextAttempt=0;idleProbeAt=0;lastConfig=d.config}
        if(!d.interactive||!activeUser()){
            val r=cleanup()
            publish(if(r==FrameEngineTransaction.Recovery.PENDING)"recovery" else "waiting","Screen locked, off, or owner inactive")
            return
        }
        if(active==null&&journal!!.load()!=null){
            if(cleanup()==FrameEngineTransaction.Recovery.PENDING){publish("recovery","Restoration pending");return}
        }
        if(now()-tempAt>=5000||tempAt==0L){temp=temperature();tempAt=now()}
        heat=d.config.thermal.paused(heat,temp)
        if(heat){
            val r=cleanup()
            publish(if(r==FrameEngineTransaction.Recovery.PENDING)"recovery" else "thermal","Thermal protection paused requests")
            return
        }
        if(active==null&&now()<idleProbeAt)return
        val observed=foreground()
        val pkg=if(observed=="com.android.systemui")active?.target?.pkg else observed
        val profile=d.config.profiles.firstOrNull{it.pkg==pkg&&(it.fg||it.sr)}
        val target=profile?.let{identity(it.pkg)}
        val next=if(profile!=null&&target!=null)Active(profile,target) else null
        if(active!=null&&active!=next){
            val r=cleanup()
            if(r==FrameEngineTransaction.Recovery.PENDING){publish("recovery","Restoration pending");return}
        }
        if(next==null){failed=null;failures=0;nextAttempt=0;idleProbeAt=now()+2000;publish("waiting","No configured foreground application");return}
        if(failed!=next){failed=next;failures=0;nextAttempt=0}
        if(active==null){
            if(failures>=3){publish("conflict",lastFailure.ifBlank{"Request rejected or changed repeatedly"}+"; switch app or restart",target=target);return}
            if(now()<nextAttempt)return
            if(!eligiblePackage(next.target.pkg)){idleProbeAt=now()+3000;publish("waiting","Application is not an enabled user app",target=target);return}
            try{
                val result=FrameEngineTransaction.apply(next.profile,next.target.pid,settings,journal!!,::pidAbsent){stillEligible(d,next.target)}
                if(!result.requested){
                    lastFailure=result.error?:"Request not retained";failures++;nextAttempt=now()+5000
                    publish(if(result.recovery==FrameEngineTransaction.Recovery.PENDING)"recovery" else "retry",result.error?:"Request not retained",target=target)
                    return
                }
                active=next;readbackAt=0L;slowReadbackAt=0L;repairRetryAt=0;failures=0
            }catch(e:Exception){lastFailure=e.message?:"Request rejected";failures++;nextAttempt=now()+5000;publish("retry",lastFailure,target=target);return}
        }
        // SolCube-style periodic repair: FI fast, GPU and SR slower.
        if(now()<repairRetryAt)return
        val at=now()
        val fastDue=readbackAt==0L||at-readbackAt>=(if(settings.lastTransport=="cli")5000L else 500L)
        val slowDue=slowReadbackAt==0L||at-slowReadbackAt>=5000L
        if(fastDue||slowDue){
            val snapshot=journal!!.load()?:error("Active request has no journal")
            val due=snapshot.entries.filter{e->if(e.key==FrameEnginePolicy.Key.FI)fastDue else slowDue}
            if(due.isNotEmpty()){
                val result=FrameEngineRepair.check(settings,due){stillEligible(d,next.target)}
                for((key,value) in result.values)readback.put(key.setting,value?:JSONObject.NULL)
                when(result.state){
                    FrameEngineRepair.State.CONFLICT->{
                        lastFailure=result.detail.take(500)
                        val r=cleanup();failures=3;nextAttempt=now()+5000
                        publish(if(r==FrameEngineTransaction.Recovery.PENDING)"recovery" else "conflict",
                            "External active request: "+lastFailure,target=target);return
                    }
                    FrameEngineRepair.State.INTERRUPTED->{
                        val r=cleanup()
                        publish(if(r==FrameEngineTransaction.Recovery.PENDING)"recovery" else "waiting",
                            "Foreground changed; restoring requests",target=target);return
                    }
                    FrameEngineRepair.State.FAILED->{
                        lastFailure=result.detail.take(500);failures++
                        if(failures>=3){
                            val r=cleanup()
                            publish(if(r==FrameEngineTransaction.Recovery.PENDING)"recovery" else "conflict",
                                "Repeated write failure: "+lastFailure,target=target)
                        }else{
                            repairRetryAt=now()+5000
                            publish("retry","Vendor reset; write failed: "+lastFailure,target=target)
                        }
                        return
                    }
                    FrameEngineRepair.State.REAPPLIED->{repairs++;failures=0;repairRetryAt=0}
                    FrameEngineRepair.State.MATCHED->{if(repairRetryAt!=0L){failures=0;repairRetryAt=0}}
                }
            }
            if(fastDue)readbackAt=now()
            if(slowDue)slowReadbackAt=now()
            lastRequest=JSONObject().put("package",next.target.pkg).put("pid",next.target.pid)
                .put("at",System.currentTimeMillis()).put("requests",JSONObject(readback.toString()))
        }
        val description=(if(next.profile.fg)"${next.profile.ratio.source}→${next.profile.ratio.target} FPS request" else "")+
            (if(next.profile.sr)(if(next.profile.fg)" + SR" else "SR request") else "")
        publish("requested",next.target.pkg+" · "+description+" · output unverified")
    }
    override fun close(){
        closed=true
        worker.shutdownNow()
        // Only the worker may touch settings/journal. If it is stuck, leave the
        // journal intact for the next authorized provider to recover.
        if(runCatching{worker.awaitTermination(4,TimeUnit.SECONDS)}.getOrDefault(false)){
            try{cleanup()}finally{release();settings.close();runner.close()}
        }
    }
}
