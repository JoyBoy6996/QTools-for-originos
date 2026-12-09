package com.qtools.originos

import kotlin.math.ceil
import kotlin.math.sqrt

/** Bounded histogram: 0.1 ms bins up to 200 ms, 1 ms to 2 s, then logarithmic bins.
 * Bucket sums retain actual interval durations; tail boundaries are approximations.
 */
internal class FrameDistribution {
    private val counts=LongArray(3840)
    private val sums=DoubleArray(counts.size)
    private var count=0L
    private var firstBin=counts.size
    private var lastBin=-1
    private var mean=0.0
    private var m2=0.0
    private var slow33=0L
    private var slow50=0L
    private var slow100=0L
    private val ranges=LongArray(5)
    private val rangeMs=DoubleArray(5)
    fun clear(){counts.fill(0);sums.fill(0.0);count=0;firstBin=counts.size;lastBin=-1;mean=0.0;m2=0.0;slow33=0;slow50=0;slow100=0;ranges.fill(0);rangeMs.fill(0.0)}
    private fun index(ms:Double):Int=when{
        ms<200 -> (ms*10).toInt().coerceIn(0,1999)
        ms<2000 -> 2000+(ms-200).toInt()
        else -> (3800+kotlin.math.floor(kotlin.math.ln(ms/2000)/kotlin.math.ln(2.0)).toInt()).coerceIn(3800,3839)
    }
    fun add(ns:Long){
        if(ns<=0)return
        val ms=ns/1e6;val i=index(ms);counts[i]++;sums[i]+=ms;firstBin=minOf(firstBin,i);lastBin=maxOf(lastBin,i)
        count++;val d=ms-mean;mean+=d/count;m2+=d*(ms-mean)
        if(ms>1000.0/30)slow33++
        if(ms>50)slow50++
        if(ms>100)slow100++
        val range=when{ms<=1000.0/120->0;ms<=1000.0/60->1;ms<=1000.0/30->2;ms<=50->3;else->4}
        ranges[range]++;rangeMs[range]+=ms
    }
    fun low(fraction:Double):Double?{
        if(count<ceil(1/fraction).toLong())return null
        val n=ceil(count*fraction).toLong().coerceAtLeast(1);var left=n;var sum=0.0
        for(i in lastBin downTo firstBin){
            if(counts[i]==0L)continue
            val used=minOf(counts[i],left);sum+=sums[i]*used/counts[i];left-=used;if(left==0L)break
        }
        return if(sum>0)n*1000/sum else null
    }
    fun percentile(q:Double):Double?{
        if(count==0L)return null
        val target=ceil(count*q).toLong().coerceAtLeast(1);var seen=0L
        for(i in firstBin..lastBin){seen+=counts[i];if(seen>=target)return sums[i]/counts[i]}
        return null
    }
    fun snapshot()=FrameStatistics(count,low(.05),low(.01),low(.001),percentile(.5),percentile(.95),percentile(.99),percentile(.999),
        if(count>1&&mean>0)100*sqrt((m2/count).coerceAtLeast(0.0))/mean else null,slow33,slow50,slow100,ranges.toList(),rangeMs.toList())
}
internal data class FrameStatistics(val count:Long,val low5:Double?,val low1:Double?,val low01:Double?,
    val p50:Double?,val p95:Double?,val p99:Double?,val p999:Double?,val jitter:Double?,
    val over33:Long,val over50:Long,val over100:Long,val ranges:List<Long>,val rangeMs:List<Double>)
internal data class AppFrameSummary(val pkg:String,val frames:Long,val observedMs:Double,val average:Double)
