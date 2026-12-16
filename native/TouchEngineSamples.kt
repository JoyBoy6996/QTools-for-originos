package com.qtools.originos

/** The app input-event estimate is not a measurement of hardware polling. */
internal class TouchEngineSamples{
    data class Result(val count:Int,val spanMs:Long){
        val samplesPerSecond get()=1000.0*(count-1)/spanMs
        val averageIntervalMs get()=spanMs.toDouble()/(count-1)
    }
    private var count=0
    private var first=0L
    private var last=0L
    private var valid=true
    fun add(time:Long){
        if(!valid)return
        if(time<0||count>=1_000_000||(count>0&&time<last)){valid=false;return}
        if(count==0)first=time
        last=time;count++
    }
    fun result():Result?=if(valid&&count>=2&&last-first>=1000)Result(count,last-first)else null
    companion object{
        fun median(values:List<Double>):Double?{
            if(values.isEmpty())return null
            val sorted=values.sorted()
            val n=sorted.size
            return if(n%2==0)(sorted[n/2-1]+sorted[n/2])/2 else sorted[n/2]
        }
    }
}
