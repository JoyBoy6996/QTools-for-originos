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
    fun capacity(startPct:Int?,endPct:Int?,startMah:Double?,endMah:Double?):Double? {
        if(startPct==null||endPct==null||startMah==null||endMah==null||startPct !in 0..100||endPct !in 0..100||endPct-startPct<20||startMah<0||endMah<=startMah)return null
        return ((endMah-startMah)*100/(endPct-startPct)).takeIf{it.isFinite()&&it in 500.0..30000.0}
    }
    fun median(values:List<Double>):Double? {
        val a=values.filter{it.isFinite()&&it>0}.sorted()
        if(a.isEmpty())return null
        val m=a.size/2
        return if(a.size%2==0)(a[m-1]+a[m])/2 else a[m]
    }
}
