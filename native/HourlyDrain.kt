package com.qtools.originos

/** Signed percentage-points/hour from matching system-battery current and full capacity.
 * Positive = discharge, negative = charge. Never double a cell or mix battery supplies. */
internal class HourlyDrain {
    companion object {
        fun rate(currentMa:Double?,fullMah:Double?,status:String?):Double? {
            if(currentMa==null||fullMah==null||!currentMa.isFinite()||!fullMah.isFinite()||fullMah<=0)return null
            if(status=="Charging"&&currentMa<=0||status=="Discharging"&&currentMa>0)return null
            return (-100.0*currentMa/fullMah).takeIf{it.isFinite()}
        }
    }
    private var lastAt=-1L
    private var lastRate=0.0
    private var area=0.0
    var coveredMs=0L
        private set
    private var charging=false
    fun reset(){lastAt=-1L;lastRate=0.0;area=0.0;coveredMs=0;charging=false}
    fun add(at:Long,rate:Double,maxGapMs:Long){
        if(at<0||at<=lastAt||!rate.isFinite())return
        if(rate<0)charging=true
        val dt=at-lastAt
        if(lastAt>=0&&dt in 1..maxGapMs&&lastRate>=0&&rate>=0){
            area+=(lastRate+rate)*0.5*dt
            coveredMs+=dt
        }
        lastAt=at;lastRate=rate
    }
    fun estimate(elapsedMs:Long):Double? {
        if(charging||elapsedMs<=0||coveredMs<=0||coveredMs>elapsedMs||coveredMs.toDouble()/elapsedMs<0.8)return null
        return (area/coveredMs).takeIf{it.isFinite()&&it>=0}
    }
}
