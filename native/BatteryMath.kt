package com.qtools.originos

/** Pure, unit-explicit battery analytics. No integration across power-state changes or unknown samples. */
internal object BatteryMath {
    data class Sample(val elapsed:Long,val uptime:Long,val wall:Long,val level:Int?,val chargeMah:Double?,val watts:Double?,val temp:Double?,val plugged:Boolean,val on:Boolean)
    data class Delta(val duration:Long,val onMs:Long,val offMs:Long,val sleepMs:Long,val usedPct:Double?,val dischargeMah:Double?,val energyWh:Double?,val powerMs:Long)
    fun delta(a:Sample,b:Sample):Delta? {
        val dt=b.elapsed-a.elapsed;val awake=b.uptime-a.uptime
        if(dt<=0||awake<0||awake>dt+20||a.plugged!=b.plugged||a.on&&dt-awake>1000)return null
        val sleep=if(a.on)0L else (dt-awake).coerceIn(0,dt)
        val pct=if(a.level!=null&&b.level!=null) (if(a.plugged)b.level-a.level else a.level-b.level).toDouble().takeIf{it in 0.0..100.0} else null
        val charge=if(a.chargeMah!=null&&b.chargeMah!=null)(if(a.plugged)b.chargeMah-a.chargeMah else a.chargeMah-b.chargeMah).takeIf{it.isFinite()&&it in 0.0..30000.0}else null
        val p=a.watts;val q=b.watts
        val energy=if(dt<=60000&&p!=null&&q!=null&&p.isFinite()&&q.isFinite()&&kotlin.math.abs(p)<=300&&kotlin.math.abs(q)<=300&&
            (if(a.plugged)p>=0&&q>=0 else p<=0&&q<=0))kotlin.math.abs((p+q)/2)*dt/3600000.0 else null
        return Delta(dt,if(a.on)dt else 0,if(a.on)0 else dt,sleep,pct,charge,energy,if(energy!=null)dt else 0)
    }
    /** An interactive heartbeat should arrive every 30s. A missing >120s
     * heartbeat is an unknown interval, not uninterrupted screen time. */
    fun gapReason(a:Sample,b:Sample):String{
        val dt=b.elapsed-a.elapsed;val awake=b.uptime-a.uptime
        return when{
            dt<=0||awake<0||awake>dt+20->"Clock discontinuity"
            kotlin.math.abs((b.wall-a.wall)-dt)>60000L->"Wall clock changed"
            a.on&&dt-awake>1000->"Screen transition not observed"
            a.on&&dt>120000L->"Delayed interactive sample"
            else->"Invalid interval"
        }
    }
    /** Short same-boot recovery is plausible, not proof of uninterrupted discharge. */
    fun canResume(boot:Int,priorBoot:Int,elapsed:Long,wall:Long,level:Int?,plugged:Boolean,s:Sample):Boolean{
        val dt=s.elapsed-elapsed
        return boot>=0&&boot==priorBoot&&elapsed>=0&&dt in 1L..120000L&&
            wall>0&&kotlin.math.abs(s.wall-wall-dt)<=2000L&&s.plugged==plugged&&
            level!=null&&s.level!=null&&(if(plugged)s.level>=level else s.level<=level)
    }
    fun recordedDelta(a:Sample,b:Sample):Delta?{
        val dt=b.elapsed-a.elapsed
        if(kotlin.math.abs((b.wall-a.wall)-dt)>60000L||a.on&&dt>120000L)return null
        return delta(a,b)
    }
    /** Never attribute an ambiguous change at the plug boundary to the old state. */
    fun plugBoundary(a:Sample,b:Sample):Pair<Sample,Delta>?{
        if(a.plugged==b.plugged)return null
        val end=b.copy(plugged=a.plugged,watts=null,chargeMah=null,level=a.level)
        val d=recordedDelta(a,end)?:return null
        return end to d.copy(usedPct=if(a.level==b.level)d.usedPct else null,dischargeMah=null,energyWh=null,powerMs=0)
    }
    fun capacity(startPct:Int?,endPct:Int?,startMah:Double?,endMah:Double?):Double? {
        if(startPct==null||endPct==null||startMah==null||endMah==null||startPct !in 0..100||endPct !in 0..100||endPct-startPct<20||startMah<0||endMah<=startMah)return null
        return ((endMah-startMah)*100/(endPct-startPct)).takeIf{it.isFinite()&&it in 500.0..30000.0}
    }
    data class Drain(val rate:Double?,val reason:String,val source:String?=null)
    /** Never infer fractional percentage from an instantaneous current sample. */
    fun drain(ms:Double?,pct:Double?,pctCovered:Boolean,mah:Double?,chargeCovered:Boolean,reference:Double?):Drain{
        if(ms==null||!ms.isFinite()||ms<300000)return Drain(null,"Learning")
        if(reference!=null&&reference.isFinite()&&reference in 500.0..30000.0&&chargeCovered&&mah!=null&&mah.isFinite()&&mah>=0){
            val value=100*mah/reference*3600000/ms
            if(value.isFinite()&&value in 0.0..100.0)return if(value>0)Drain(value,"Estimated","counter")else Drain(null,"No counter change","counter")
        }
        if(!pctCovered||pct==null||!pct.isFinite()||pct<0)return Drain(null,"Insufficient data")
        if(pct==0.0)return Drain(null,"No 1% drop","level")
        val value=pct*3600000/ms
        return if(value.isFinite())Drain(value,"Observed","level")else Drain(null,"Insufficient data")
    }
    fun monitoringMode(saved:String?)=if(saved in setOf("efficient","manual","continuous"))"continuous" else "off"
    fun refreshDelay(interactive:Boolean,registered:Boolean):Long?=if(interactive&&registered)30000L else null
    const val RETENTION_DAYS=50
    fun retentionCutoff(now:Long):Long=now-RETENTION_DAYS*86400000L
    /** Recent observed charging pace, not a guarantee about the final taper. */
    fun chargeEta(points:List<Pair<Long,Int>>,level:Int,target:Int):Long?{
        if(level !in 0..100||target !in 1..100||level>=target)return null
        val valid=points.filter{it.first>=0&&it.second in 0..100}
        val last=valid.lastOrNull()?:return null
        if(kotlin.math.abs(last.second-level)>1)return null
        val first=valid.firstOrNull{it.first>=last.first-900000L}?:return null
        val elapsed=last.first-first.first;val gained=last.second-first.second
        if(elapsed<300000||gained<3)return null
        if(valid.zipWithNext().any{(a,b)->b.first<a.first})return null
        return ((target-level).toDouble()*elapsed/gained).toLong().takeIf{it>0}
    }
    fun median(values:List<Double>):Double? {
        val a=values.filter{it.isFinite()&&it>0}.sorted()
        if(a.isEmpty())return null
        val m=a.size/2
        return if(a.size%2==0)(a[m-1]+a[m])/2 else a[m]
    }
}
