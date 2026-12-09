package com.qtools.originos

import org.json.JSONObject

/** Shared decoder for CSV, PDF and PNG. The original coarse payload is retained
 * for legacy sessions, failed detail transfers and sessions beyond the detail cap. */
internal object ReportFpsTimeline {
    data class Point(val start:Long,val end:Long,val fps:Double,val count:Long,val observedMs:Double,
        val minMs:Double,val peakMs:Double,val firstAt:Long?=null,val lastAt:Long?=null,
        val coverageMs:Double?=null,val segment:Long?=null,val valid:Boolean=true,val packageName:String?=null)
    fun detailed(item:JSONObject):Boolean{
        val through=item.optInt("detailThrough",-1)
        return item.optInt("detailVersion") in 1..2&&item.optJSONArray("fpsDetail")!=null&&through in 0..RecordingTimeline.detailLimit(item.optInt("detailVersion"))&&
            through==item.optInt("detailStoredThrough",-2)&&item.optLong("recordingElapsedMs",Long.MAX_VALUE)<=item.optLong("detailLimitMs",0)
    }
    fun resolution(item:JSONObject):String=when{
        detailed(item)->if(item.optInt("detailVersion")==2)"250ms samples · ≥80% coverage" else "1s samples · ≥80% coverage"
        item.optInt("detailVersion") in 1..2->"Compact history · detail unavailable or limit exceeded"
        item.has("bucketMs")->(item.optLong("bucketMs")/1000.0).toString()+"s recorded buckets"
        else->"Legacy recorded buckets"
    }
    fun points(item:JSONObject):List<Point>{
        val elapsed=item.optLong("recordingElapsedMs",item.optDouble("observedMs",0.0).toLong()).coerceAtLeast(1)
        if(detailed(item)){
            val width=RecordingTimeline.detailWidth(item.optInt("detailVersion"))
            val limit=RecordingTimeline.detailLimit(item.optInt("detailVersion"))
            val a=item.getJSONArray("fpsDetail")
            return (0 until a.length()).mapNotNull{i->
                val p=a.optJSONArray(i)?:return@mapNotNull null
                if(p.length() !in 10..11)return@mapNotNull null
                val index=p.optLong(0,-1);val count=p.optLong(1);val observed=p.optDouble(2)
                val min=p.optDouble(3);val peak=p.optDouble(4);val first=p.optDouble(5);val last=p.optDouble(6);val coverage=p.optDouble(7)
                val segment=p.optLong(8,-1)
                if(index !in 0 until limit.toLong()||index*width>=elapsed||count<=0||!observed.isFinite()||observed<=0||
                    !min.isFinite()||min<=0||!peak.isFinite()||peak<min||!first.isFinite()||!last.isFinite()||first>last||
                    !coverage.isFinite()||coverage !in 0.0..width.toDouble()||segment<0)return@mapNotNull null
                val start=index*width;val end=minOf(elapsed,start+width)
                val firstAt=first.toLong().coerceIn(start,end);val lastAt=last.toLong().coerceIn(start,end)
                if(lastAt<=firstAt)return@mapNotNull null
                Point(start,end,count*1000.0/observed,count,observed,min,peak,firstAt,lastAt,coverage,segment,p.optBoolean(9,false),p.opt(10) as? String)
            }.sortedBy{it.start}
        }
        val a=item.optJSONArray("points")?:return emptyList()
        val w=item.optLong("bucketMs",1000).coerceAtLeast(1)
        return (0 until a.length()).mapNotNull{i->
            val p=a.optJSONObject(i)?:return@mapNotNull null
            val at=p.optDouble("ms");val fps=p.optDouble("fps")
            if(!at.isFinite()||at<0||at>elapsed||!fps.isFinite()||fps<=0)return@mapNotNull null
            val start=p.optLong("startMs",(at/w).toLong()*w);val end=minOf(elapsed,p.optLong("endMs",start+w))
            if(start<0||end<=start)return@mapNotNull null
            val count=p.optLong("count",1).coerceAtLeast(1);val average=1000/fps
            val min=p.optDouble("minMs",average).takeIf{it.isFinite()&&it>0}?:average
            val max=p.optDouble("peakMs",average).takeIf{it.isFinite()&&it>0}?:average
            Point(start,end,fps,count,p.optDouble("observedMs",count*average),min,max)
        }.sortedBy{it.start}
    }
}
