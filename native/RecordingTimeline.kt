package com.qtools.originos

import java.util.TreeMap
import kotlin.math.sqrt

/** 1s or 250ms windows indexed by elapsed realtime. Only sealed windows are transferred.
 * At most two hours of detail; full-session summary continues beyond the detail cap.
 * Unknown or mixed-source windows are retained for frame-time inspection but excluded
 * from sampled FPS statistics. All raw interval statistics remain independent. */
internal class RecordingTimeline(private val widthMs:Long=1000L,private val retain:Boolean=true) {
    init { require(widthMs==1000L||widthMs==250L) }
    private val widthNs=widthMs*1_000_000L
    private val limit=(7_200_000L/widthMs).toInt()
    companion object {
        const val WIDTH_NS = 1_000_000_000L
        const val LIMIT = 7200
        const val PAGE = 256
        const val FINE_LIMIT=28800
        fun detailLimit(version:Int)=if(version==2)FINE_LIMIT else LIMIT
        fun detailWidth(version:Int)=if(version==2)250L else 1000L
    }
    internal data class Point(val index:Int,val frames:Long,val observedMs:Double,
        val minMs:Double,val peakMs:Double,val firstMs:Double,val lastMs:Double,
        val coverageMs:Double,val segment:Long,val valid:Boolean,val packageName:String?) {
        val fps:Double get() = frames*1000.0/observedMs
    }
    internal data class Stats(val count:Long,val min:Double?,val max:Double?,val jitter:Double?)
    private class Bin(val index:Long,val segment:Long,val packageName:String,val widthNs:Long) {
        var count=0L; var ns=0.0; var min=Long.MAX_VALUE; var max=0L
        var first=Long.MAX_VALUE; var last=0L; var covered=0L; var mixed=false
        fun add(from:Long,to:Long,seg:Long) {
            val d=to-from
            count++;ns+=d;min=minOf(min,d);max=maxOf(max,d)
            cover(from,to,seg)
        }
        // Coverage is intersection with the bucket, independent of where the frame ends.
        fun cover(from:Long,to:Long,seg:Long){
            val start=index*widthNs;val end=start+widthNs
            val a=maxOf(from,start);val b=minOf(to,end)
            if(b<=a)return
            first=minOf(first,a);last=maxOf(last,b)
            covered=(covered+b-a).coerceAtMost(widthNs)
            if(seg!=segment)mixed=true
        }
        fun valid()=!mixed&&covered>=widthNs*4/5
        fun point()=Point(index.toInt(),count,ns/1e6,min/1e6,max/1e6,first/1e6,last/1e6,covered/1e6,segment,valid(),if(mixed)null else packageName)
    }
    private val sealed=TreeMap<Int,Point>()
    private var open:Bin?=null
    private var through=0
    private var acknowledged=0
    private var previousEnd:Long?=null
    private var previousPkg:String?=null
    private var segment=0L
    private var n=0L;private var mean=0.0;private var m2=0.0
    private var minimum:Double?=null;private var maximum:Double?=null
    fun clear(){
        sealed.clear();open=null;through=0;acknowledged=0;previousEnd=null;previousPkg=null;segment=0
        n=0;mean=0.0;m2=0.0;minimum=null;maximum=null
    }
    fun discontinuity(){if(previousEnd!=null){segment++;previousEnd=null;previousPkg=null}}
    fun add(pkg:String,from:Long,to:Long){
        if(from<0||to<=from)return
        val index=(to-1)/widthNs
        val current=open
        if(current!=null&&index<current.index)return
        if(previousEnd!=null&&(previousEnd!=from||previousPkg!=pkg))discontinuity()
        previousEnd=to;previousPkg=pkg
        if(current==null||current.index!=index){
            // A crossing interval contributes coverage to the preceding populated window,
            // but its frame count and full interval duration belong only to its end window.
            current?.cover(from,to,segment)
            seal()
            through=maxOf(through,minOf(index,limit.toLong()).toInt())
            open=Bin(index,segment,pkg,widthNs)
        }
        open!!.add(from,to,segment)
    }
    private fun seal(){
        val b=open?:return
        if(retain&&b.index<limit)sealed[b.index.toInt()]=b.point()
        if(b.valid()){
            val fps=b.count*1e9/b.ns
            n++;val delta=fps-mean;mean+=delta/n;m2+=delta*(fps-mean)
            minimum=minimum?.let{minOf(it,fps)}?:fps
            maximum=maximum?.let{maxOf(it,fps)}?:fps
        }
        through=maxOf(through,minOf(b.index+1,limit.toLong()).toInt())
        open=null
    }
    fun finish(elapsedMs:Long){
        seal()
        through=maxOf(through,minOf((elapsedMs.coerceAtLeast(0)+widthMs-1)/widthMs,limit.toLong()).toInt())
    }
    fun through()=through
    fun stats()=Stats(n,minimum,maximum,if(n>1&&mean>0)100*sqrt((m2/n).coerceAtLeast(0.0))/mean else null)
    /** Only call after the app commits contiguous pages to durable history. */
    fun acknowledge(until:Int){
        require(until in 0..through)
        if(until<=acknowledged)return
        sealed.headMap(until,false).clear()
        acknowledged=until
    }
    fun page(from:Int,until:Int):List<Point>{
        require(from>=acknowledged&&until>=from&&until<=through&&until-from<=PAGE)
        return sealed.subMap(from,true,until,false).values.toList()
    }
}
