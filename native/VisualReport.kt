package com.qtools.originos

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import org.json.JSONObject
import java.io.File
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.*

/** Visual reports derive from saved measurements; no screenshots or fabricated samples. */
internal object VisualReport {
    private const val W=600f
    private val BG=0xff101112.toInt()
    private val CARD=0xff18191b.toInt()
    private val INK=0xfff3f3f3.toInt()
    private val MUTED=0xffb3b3b3.toInt()
    private val GRID=0xff424242.toInt()
    private val MINT=0xff22c55e.toInt()
    private val ORANGE=0xfff97316.toInt()
    private val BLUE=0xff2196f3.toInt()
    private val nonPrimePalette=intArrayOf(0xff82b6f2.toInt(),0xfff5d17f.toInt(),0xffb2d780.toInt(),0xff4265eb.toInt(),0xffa855f7.toInt(),0xff14b8a6.toInt(),0xfff97316.toInt(),0xff737373.toInt())
    internal data class Point(val start:Long,val end:Long,val avg:Double,val min:Double,val max:Double,val firstAt:Long?=null,val lastAt:Long?=null,val segment:Long?=null)
    internal data class Series(val label:String,val unit:String,val color:Int,val points:List<Point>,val expected:Long=0,val cpuAxisMax:Double?=null)
    internal data class Chart(val title:String,val series:List<Series>,val spikes:Boolean=false,val footer:String?=null)
    internal data class Metric(val label:String,val value:String,val unit:String)
    internal data class Summary(val title:String,val description:String,val average:String,val hasAverage:Boolean,val lowWarning:Boolean,val performance:List<Metric>,val thermal:List<Metric>)
    private data class Block(val height:Float,val draw:(Sheet,Float)->Unit)
    private fun fmt(n:Double,d:Int=1)=if(n.isFinite())String.format(Locale.US,"%."+d+"f",n)else "-"
    private fun duration(ms:Long):String { val s=ms.coerceAtLeast(0)/1000;return if(s>=60) (s/60).toString()+"m "+(s%60)+"s" else s.toString()+"s" }
    private fun value(o:JSONObject?,k:String)=o?.optDouble(k,Double.NaN)?:Double.NaN
    internal class Data(val item:JSONObject){
        val end=item.optLong("recordingElapsedMs",item.optDouble("observedMs",0.0).toLong()).coerceAtLeast(1)
        val telemetry=item.optJSONObject("telemetry")
        val series=telemetry?.optJSONObject("series")?:JSONObject()
        val meta=telemetry?.optJSONObject("metadata")?:JSONObject()
        val clusters=telemetry?.optJSONObject("clusters")?:JSONObject()
        val stats=item.optJSONObject("frameStatistics")
        val bucket=telemetry?.optLong("bucketMs",500)?.coerceAtLeast(1)?:500L
        // Match the same recorded policy membership and prime evidence as ReportModel.
        private val policyColors:Map<String,Int> by lazy {
            val ids=(clusters.keys().asSequence().mapNotNull{it.toIntOrNull()?.takeIf{v->v>=0}}+
                series.keys().asSequence().mapNotNull{Regex("^core(\\d+)(?:MHz|Usage|Limit)$").matchEntire(it)?.groupValues?.get(1)?.toIntOrNull()}).distinct().sorted().toList()
            val groups=ids.groupBy{clusters.optString(it.toString(),"core"+it)}
            val requested=mapOf("0,1" to 0xff82b6f2.toInt(),"2,3,4" to 0xfff5d17f.toInt(),"5,6" to 0xffb2d780.toInt(),"7" to 0xffe56680.toInt())
            if(groups.size==requested.size&&groups.values.all{requested.containsKey(it.joinToString(","))}){
                groups.mapValues{requested.getValue(it.value.joinToString(","))}
            }else{
                val maxima=groups.mapValues{(_,members)->members.flatMap{id->listOf(value(series.optJSONObject("core"+id+"Limit"),"max"),value(series.optJSONObject("core"+id+"MHz"),"max"))}.filter{it.isFinite()&&it>0}.maxOrNull()?:0.0}
                val highest=maxima.values.maxOrNull()?:0.0
                val candidates=maxima.filterValues{it==highest}.keys
                val hardwareMax=value(meta,"cpuMaxMHz")
                val candidate=candidates.singleOrNull()
                val prime=candidate?.takeIf{clusters.length()>0&&hardwareMax.isFinite()&&hardwareMax>0&&highest==hardwareMax&&maxima.values.all{v->v>0}&&groups[it]?.size==1}
                var index=0
                groups.keys.associateWith{if(it==prime)0xffe56680.toInt() else nonPrimePalette[index++%nonPrimePalette.size]}
            }
        }
        fun track(key:String,label:String,unit:String,color:Int,negate:Boolean=false):Series?{
            val factor=when(unit){"GiB"->1.073741824;"MiB/s"->1.048576;"kB/s"->0.001;else->1.0}
            val displayUnit=when(unit){"GiB"->"GB";"MiB/s","kB/s"->"MB/s";else->unit}
            val tr=series.optJSONObject(key)?:return null
            val a=tr.optJSONArray("points")?:return null
            val pts=(0 until a.length()).mapNotNull { i->
                val p=a.optJSONArray(i)?:return@mapNotNull null
                val index=p.optLong(0,-1);val avg=p.optDouble(1)*factor;val min=p.optDouble(2)*factor;val max=p.optDouble(3)*factor
                if(index<0||index>end/bucket||!avg.isFinite()||!min.isFinite()||!max.isFinite()||min>avg||avg>max||p.optLong(4)<=0)return@mapNotNull null
                Point(index*bucket,minOf(end,(index+1)*bucket),if(negate)-avg else avg,if(negate)-max else min,if(negate)-min else max,
                    p.optLong(5,-1).takeIf { it>=0 },p.optLong(6,-1).takeIf { it>=0 })
            }.sortedBy { it.start }
            val expected=tr.optLong("expectedMs",0)
            return if(pts.isEmpty())null else Series(label,displayUnit,color,pts,if(key in setOf("diskReadMiBs","diskWriteMiBs")&&expected==1000L)5000L else expected)
        }
        fun fps(interval:Boolean):Series?{
            val p=ReportFpsTimeline.points(item).filter{interval||it.valid}.map{
                val v=if(interval)1000/it.fps else it.fps
                Point(it.start,it.end,v,if(interval)it.minMs else v,if(interval)it.peakMs else v,it.firstAt,it.lastAt,it.segment)
            }
            return if(p.isEmpty())null else Series(if(interval)"Frame interval" else "FPS",if(interval)"ms" else "FPS",if(interval)0xff06b6d4.toInt() else BLUE,p)
        }
        fun core(suffix:String):List<Series>{
            val ids=series.keys().asSequence().filter { it.matches(Regex("core\\d+"+suffix)) }.mapNotNull{it.removePrefix("core").removeSuffix(suffix).toIntOrNull()}.sorted().toList()
            val groups=ids.filter{clusters.optString(it.toString()).isNotBlank()}.groupBy{clusters.optString(it.toString())}
            val unit=if(suffix=="Usage")"%" else "MHz"
            val cpuMax=if(suffix=="MHz"){
                val recorded=series.keys().asSequence().filter{it.matches(Regex("core\\d+(MHz|Limit)"))}.mapNotNull{value(series.optJSONObject(it),"max").takeIf{v->v.isFinite()&&v>0}}.maxOrNull()?:0.0
                val observed=ids.mapNotNull{track("core"+it+suffix,"",unit,0)}.flatMap{it.points}.maxOfOrNull{it.max}?:0.0
                maxOf(value(meta,"cpuMaxMHz").takeIf{it.isFinite()&&it>0}?:0.0,recorded,observed).takeIf{it>0}?:300.0
            }else null
            return groups.entries.mapNotNull { (policy,members)->
                val color=policyColors[policy]?:nonPrimePalette[0]
                val tracks=members.mapNotNull{track("core"+it+suffix,"CPU "+it,unit,color)}
                if(tracks.isEmpty())return@mapNotNull null
                val p=tracks.flatMap{it.points}.groupBy{it.start}.entries.sortedBy{it.key}.map{(at,points)->
                    Point(at,points.maxOf{it.end},points.map{it.avg}.average(),points.minOf{it.min},points.maxOf{it.max},points.mapNotNull{it.firstAt}.minOrNull(),points.mapNotNull{it.lastAt}.maxOrNull())
                }
                val clusterMembers=clusters.keys().asSequence().mapNotNull{it.toIntOrNull()}.filter{it>=0&&clusters.optString(it.toString())==policy}.sorted().toList()
                Series("CPU "+clusterMembers.joinToString(","),unit,color,p,tracks.first().expected,cpuMax)
            }
        }
        fun footer(key:String,unit:String,negate:Boolean=false):String?{
            val t=series.optJSONObject(key)?:return null
            val factor=when(unit){"GiB"->1.073741824;"MiB/s"->1.048576;"kB/s"->0.001;else->1.0}
            val displayUnit=when(unit){"GiB"->"GB";"MiB/s","kB/s"->"MB/s";else->unit}
            val lo=value(t,"min")*factor;val hi=value(t,"max")*factor;val mean=value(t,"avg")*factor
            return "MAX "+fmt(if(negate)-lo else hi)+" "+displayUnit+"    MIN "+fmt(if(negate)-hi else lo)+" "+displayUnit+"    AVG "+fmt(if(negate)-mean else mean)+" "+displayUnit
        }
        fun primary():List<Chart>{
            val f=fps(false);val frame=fps(true)
            val battery=track("batteryC","Battery temp","°C",ORANGE)
            val cpu=core("Usage")
            val gpu=track("gpuUsage","GPU","%",0xffa855f7.toInt())
            val power=track("batteryPowerW","Battery draw","W",0xffeab308.toInt(),true)
            val charge=track("batteryPercent","Charge","%",0xff2563eb.toInt())
            return listOf(
                Chart(if(battery!=null)"FPS & temperature"else if(cpu.isNotEmpty()||gpu!=null)"FPS & utilization"else "FPS",listOfNotNull(f,battery).let{if(battery==null)it+cpu+listOfNotNull(gpu)else it},footer=ReportFpsTimeline.resolution(item)+" · valid samples linked"),
                Chart("Frame time (bucket intervals)",listOfNotNull(frame),true,frame?.let{val a=item.optJSONArray("points");val peaks=ReportFpsTimeline.detailed(item)||a!=null&&(0 until a.length()).any{i->value(a.optJSONObject(i),"peakMs")>0};(if(peaks)"MAX "else "MAX AVG ")+fmt(it.points.maxOf{p->p.max})+" ms"}),
                Chart("CPU usage",cpu),
                Chart("CPU frequency",core("MHz")),
                Chart("Power & battery capacity",listOfNotNull(power,charge),footer=footer("batteryPowerW","W",true)),
                Chart("CPU temperature",listOfNotNull(track("cpuTemperature","CPU temperature","°C",ORANGE)),footer=footer("cpuTemperature","°C"))
            ).filter{it.series.isNotEmpty()}
        }
        fun additional():List<Chart>{
            val extras=listOf(
                Triple("gpuFrequency","GPU frequency","MHz"),Triple("gpuUsage","GPU utilization","%"),Triple("gpuTemperature","GPU temperature","°C"),
                Triple("batteryC","Battery temperature","°C"),Triple("batteryMa","Battery current","mA"),Triple("batteryVoltage","Battery voltage","V"),
                Triple("ramUsed","RAM used","GiB"),Triple("ramAvailable","RAM available","GiB"),Triple("swapUsed","Swap used","GiB"),Triple("memoryFrequency","DDR frequency","MHz"),
                Triple("rxKBps","Device network receive","kB/s"),Triple("txKBps","Device network send","kB/s"),Triple("diskReadMiBs","Storage read","MiB/s"),Triple("diskWriteMiBs","Storage write","MiB/s"),
                Triple("thermalStatus","Thermal severity","level"),Triple("thermalHeadroom","Thermal headroom","ratio"),Triple("dashboardDisplayHz","Display refresh","Hz")
            )
            return extras.mapNotNull{(k,l,u)->track(k,l,u,BLUE)?.let{Chart(l,listOf(it),footer=footer(k,u))}}+
                listOf(Chart("CPU policy limits",core("Limit"))).filter{it.series.isNotEmpty()}
        }
        fun metrics():List<Metric>{
            val sampled=item.optJSONObject("sampleStatistics")
            val unit=if(sampled!=null)"1s FPS"else if(item.optString("minimumKind")=="interval")"Interval FPS"else "FPS"
            return listOf(Metric("MAX",fmt(value(sampled?:item,"maximum")),unit),Metric("MIN",fmt(value(sampled?:item,"minimum")),unit),
                Metric("AVG",fmt(value(item,"average")),"FPS"),Metric("JITTER",fmt(value(sampled?:stats,"jitter")),if(sampled!=null)"1s FPS %"else "Interval %"),
                Metric("5% LOW",fmt(value(stats,"low5")),"FPS"),Metric("AVG",fmt(value(series.optJSONObject("cpuTemperature"),"avg")),"CPU °C"),
                Metric("MAX",fmt(value(series.optJSONObject("batteryC"),"max")),"Battery °C"),Metric("AVG",fmt(value(telemetry,"averageDischargeW"),2),"Discharge W"))
        }
        private fun measuredBatteryDrop():Double{
            val elapsed=value(item,"recordingElapsedMs")
            val covered=value(telemetry,"currentCoverageMs")
            val consumed=value(telemetry,"consumedMah")
            return if(elapsed.isFinite()&&elapsed>0&&covered.isFinite()&&covered>0&&covered<=elapsed&&consumed.isFinite()&&consumed>=0)consumed else Double.NaN
        }
        fun summary():Summary{
            val avg=value(item,"average").takeIf{it.isFinite()&&it>0}
            val low=value(stats,"low5").takeIf{it.isFinite()}
            val minimum=fps(false)?.points?.minOfOrNull{it.avg}
            val cpu=series.optJSONObject("cpuTemperature")
            val peak=value(cpu,"max").takeIf{it.isFinite()}
            val elapsed=value(item,"recordingElapsedMs")
            val observed=value(item,"observedMs")
            val coverage=if(elapsed.isFinite()&&elapsed>0&&observed.isFinite()&&observed>=0)observed/elapsed else null
            val tier=avg?.let{a->listOf(30,40,45,60,90,120,144,165).firstOrNull{abs(a-it)<=it*.05}}
            val title=if(avg==null)"FPS unavailable" else if(tier==null)"Measured FPS" else "Near "+tier+" FPS"
            val parts=mutableListOf<String>()
            if(avg==null)parts.add("No valid average FPS.")
            else if(minimum!=null&&minimum<avg*.75)parts.add("Lowest plotted FPS: "+fmt(minimum)+".")
            else if(low!=null)parts.add("5% low: "+fmt(low)+" FPS.")
            else parts.add("Recorded average FPS; stability data unavailable.")
            if(peak!=null)parts.add("CPU peaked at "+fmt(peak)+"°C.")
            if(coverage!=null&&coverage<.8)parts.add("Limited FPS coverage (<80%).")
            val sampled=item.optJSONObject("sampleStatistics")
            val unit=if(sampled!=null)"1s FPS"else if(item.optString("minimumKind")=="interval")"Interval FPS"else "FPS"
            return Summary(title,parts.joinToString(" "),fmt(avg?:Double.NaN),avg!=null,avg!=null&&low!=null&&low<avg*.8,
                listOf(Metric("Max",fmt(value(sampled?:item,"maximum")),unit),Metric("Min",fmt(value(sampled?:item,"minimum")),unit),Metric("5% low",fmt(low?:Double.NaN),"FPS"),Metric("Jitter",fmt(value(sampled?:stats,"jitter")),if(sampled!=null)"1s FPS %"else "Interval %")),
                listOf(Metric("CPU avg",fmt(value(cpu,"avg")),"°C"),Metric("Battery max",fmt(value(series.optJSONObject("batteryC"),"max")),"°C"),Metric("Avg discharge",fmt(value(telemetry,"averageDischargeW"),2),"W"),Metric("Battery drop",fmt(measuredBatteryDrop(),2),"mAh")))
        }
        fun warnings():List<String>{
            val out=mutableListOf<String>()
            for((key,label,threshold) in listOf(Triple("cpuTemperature","CPU",90.0),Triple("gpuTemperature","GPU",90.0),Triple("batteryC","Battery",45.0))){
                val t=series.optJSONObject(key);val max=value(t,"max")
                if(max.isFinite()&&max>=threshold){
                    val above=if(label!="Battery"&&t!=null&&t.has("above90Ms"))" · ≥90°C ~"+duration(t.optLong("above90Ms"))else ""
                    out.add(label+" temperature "+fmt(max)+"°C"+above)
                }
            }
            return out
        }
        fun observations():List<String>{
            val out=warnings().toMutableList()
            val count=stats?.optLong("over50",-1)?:-1
            if(count>0)out.add(count.toString()+" measured presentation intervals exceeded 50 ms.")
            val cov=value(item,"observedMs")/end*100
            if(cov.isFinite())out.add("Presentation coverage "+fmt(cov.coerceIn(0.0,100.0))+"%.")
            val avg=value(item,"average");val low=value(stats,"low5")
            if(avg>0&&low.isFinite())out.add("5% low is "+fmt(low/avg*100)+"% of average FPS.")
            val fps=fps(false);val gpu=track("gpuUsage","GPU","%",MINT)
            if(fps!=null&&gpu!=null&&avg>0){
                val matches=fps.points.count { p->p.avg<avg*.75&&gpu.points.any{q->(p.start+p.end)/2>=q.start&&(p.start+p.end)/2<q.end&&q.avg>=90} }
                if(matches>0)out.add(matches.toString()+" low-FPS buckets coincided with ≥90% GPU load; possible GPU pressure, not proof of cause.")
            }
            if(out.isEmpty())out.add("No additional observations from the available measurements.")
            return out
        }
    }
    private class Sheet(val canvas:Canvas){
        private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
        fun rect(x:Float,y:Float,w:Float,h:Float,color:Int,r:Float=0f){
            paint.style=Paint.Style.FILL;paint.color=color;canvas.drawRoundRect(RectF(x,y,x+w,y+h),r,r,paint)
        }
        fun text(s:String,x:Float,y:Float,size:Float=11f,color:Int=INK,bold:Boolean=false,align:Paint.Align=Paint.Align.LEFT){
            paint.style=Paint.Style.FILL;paint.color=color;paint.textSize=size;paint.typeface=if(bold)Typeface.DEFAULT_BOLD else Typeface.DEFAULT;paint.textAlign=align
            canvas.drawText(s,x,y,paint);paint.textAlign=Paint.Align.LEFT
        }
        fun line(x1:Float,y1:Float,x2:Float,y2:Float,color:Int=GRID,width:Float=1f,dash:Boolean=false){
            paint.style=Paint.Style.STROKE;paint.color=color;paint.strokeWidth=width;paint.pathEffect=if(dash)DashPathEffect(floatArrayOf(2f,3f),0f)else null
            canvas.drawLine(x1,y1,x2,y2,paint);paint.pathEffect=null
        }
        fun ring(x:Float,y:Float,r:Float,color:Int){
            paint.style=Paint.Style.STROKE;paint.color=color;paint.strokeWidth=11f;paint.pathEffect=null
            canvas.drawCircle(x,y,r,paint);paint.style=Paint.Style.FILL
        }
        fun dot(x:Float,y:Float,color:Int){paint.style=Paint.Style.FILL;paint.color=color;canvas.drawCircle(x,y,1.4f,paint)}
        fun label(s:String,x:Float,y:Float,maxWidth:Float,size:Float=11f,color:Int=INK,bold:Boolean=false){
            paint.textSize=size;paint.typeface=if(bold)Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            val n=paint.breakText(s,true,maxWidth,null)
            text(if(n<s.length)s.take((n-1).coerceAtLeast(0))+"…"else s,x,y,size,color,bold)
        }
        fun icon(context:Context,pkg:String,x:Float,y:Float){
            try{
                val icon=context.packageManager.getApplicationIcon(pkg)
                icon.setBounds(x.toInt(),y.toInt(),(x+38).toInt(),(y+38).toInt());icon.draw(canvas)
            }catch(_:Exception){rect(x,y,38f,38f,CARD,8f);text("Q",x+19,y+26,21f,MINT,true,Paint.Align.CENTER)}
        }
        fun chart(c:Chart,y:Float,end:Long,height:Float){
            rect(16f,y,568f,height,CARD,11f);text(c.title,29f,y+21,13f,INK,true)
            val units=c.series.map{it.unit}.distinct();val first=units.first();val second=units.getOrNull(1)
            val ticks=units.associateWith{u->
                val points=c.series.filter{it.unit==u}.flatMap{it.points}
                val rawLo=points.minOf{it.min};val rawHi=points.maxOf{it.max}
                val pad=maxOf(if(u=="°C")2.0 else 1.0,(rawHi-rawLo)*.12,abs(rawHi)*.025)
                val lo=if(u=="°C")rawLo-pad else if(u=="MHz")maxOf(0.0,rawLo-pad) else minOf(0.0,rawLo)
                val hi=if(u=="°C"||u=="MHz")rawHi+pad else maxOf(if(u=="%")100.0 else if(u=="FPS")60.0 else 1.0,rawHi)
                val cpuMax=c.series.filter{it.unit==u}.mapNotNull{it.cpuAxisMax}.maxOrNull()
                if(u=="FPS")axisScale(u,0.0,maxOf(144.0,rawHi)) else if(cpuMax!=null)axisScale(u,0.0,maxOf(cpuMax,rawHi),true) else axisScale(u,lo,hi)
            }
            val left=54f;val right=if(second==null)570f else 548f
            val legendRows=ceil(c.series.size/4.0).toInt().coerceAtLeast(1)
            val bottom=y+height-35f-legendRows*13-(if(c.footer!=null)14 else 0)
            val top=y+39f
            fun py(v:Double,u:String):Float{val t=ticks.getValue(u);fun f(n:Double)=if(u=="ms"&&t.last()>200)ln1p(maxOf(0.0,n)/10)else n
                return bottom-(bottom-top)*((f(v)-f(t.first()))/(f(t.last())-f(t.first()))).coerceIn(0.0,1.0).toFloat()}
            fun px(v:Long)=left+(right-left)*(v.toDouble()/end).coerceIn(0.0,1.0).toFloat()
            val cpuFrequency=c.series.any{it.cpuAxisMax!=null}
            val firstTicks=ticks.getValue(first)
            for((i,t) in firstTicks.withIndex()){val yy=py(t,first);line(left,yy,right,yy,GRID,.65f,true);if(!cpuFrequency||first!="MHz"||showCpuTickLabel(firstTicks,i,bottom-top))text(if(cpuFrequency&&first=="MHz")fmt(t,3).trimEnd('0').trimEnd('.') else tick(t),left-5,yy+3,8f,MUTED,align=Paint.Align.RIGHT)}
            if(second!=null)for(t in ticks.getValue(second)){val yy=py(t,second);text(tick(t),right+5,yy+3,8f,MUTED)}
            text(first+if(first=="ms"&&ticks.getValue(first).last()>200)" · log scale" else "",left,top-5,8f,MUTED);if(second!=null)text(second,right,top-5,8f,MUTED,align=Paint.Align.RIGHT)
            for(i in 0..5){val at=end*i/5;val xx=px(at);line(xx,top,xx,bottom,0xff303030.toInt(),.6f);text(duration(at).replace(" ",""),xx,bottom+12,8f,MUTED,align=if(i==0)Paint.Align.LEFT else if(i==5)Paint.Align.RIGHT else Paint.Align.CENTER)}
            canvas.save();canvas.clipRect(left,top,right,bottom)
            for(s in c.series){
                var prev:Point?=null
                for(p in s.points){
                    val xx=px((p.firstAt?:p.start)+((p.lastAt?:p.end)-(p.firstAt?:p.start))/2)
                    if(c.spikes){rect(px(p.start),py(p.avg,s.unit),maxOf(.5f,px(p.end)-px(p.start)),maxOf(0f,py(0.0,s.unit)-py(p.avg,s.unit)),s.color);line(xx,py(0.0,s.unit),xx,py(p.max,s.unit),s.color,1.3f)}
                    else{
                        val old=prev
                        val linked=old!=null&&when{s.unit=="FPS"->(old.segment==null&&p.segment==null)||old.segment==p.segment;old.segment!=null||p.segment!=null->old.segment==p.segment&&p.start<=old.end+1;s.expected>0&&p.firstAt!=null&&old.lastAt!=null->p.firstAt-old.lastAt<=s.expected*2.5;else->p.start<=old.end+1}
                        if(linked&&old!=null)line(px((old.firstAt?:old.start)+((old.lastAt?:old.end)-(old.firstAt?:old.start))/2),py(old.avg,s.unit),xx,py(p.avg,s.unit),s.color,1.2f)else dot(xx,py(p.avg,s.unit),s.color)
                        if(p.max>p.min)line(xx,py(p.min,s.unit),xx,py(p.max,s.unit),s.color,.6f)
                    }
                    prev=p
                }
            }
            canvas.restore()
            c.series.forEachIndexed{i,s->val xx=30f+(i%4)*137f;val yy=bottom+27f+(i/4)*13f;rect(xx,yy-7,6f,6f,s.color,1f);label(s.label,xx+10,yy,122f,9f,s.color)}
            if(c.footer!=null)text(c.footer,300f,y+height-9,9f,MUTED,align=Paint.Align.CENTER)
        }
    }
    private fun tick(v:Double)=if(abs(v)>=10||v%1==0.0)fmt(v,0)else fmt(v,1)
    internal fun axisScale(unit:String,lo:Double,hi:Double,cpuFrequency:Boolean=false):List<Double>{
        if(unit=="ms"&&hi>200&&hi.isFinite()){val result=mutableListOf(0.0,10.0,30.0,100.0);var v=300.0;while(v<hi){result.add(round(v));v*=3.3333333};if(hi/result.last()<1.35&&result.size>4)result.removeAt(result.lastIndex);result.add(maxOf(ceil(hi),result.last()+1));return result}
        if(unit=="FPS"&&lo==0.0&&hi<=600.0){val result=mutableListOf(0.0,30.0,60.0,90.0,120.0,144.0);if(hi>144.0){var v=180.0;while(v<=maxOf(180.0,ceil(hi/30)*30)){result.add(v);v+=30}};return result}
        if(unit=="MHz"&&cpuFrequency&&hi.isFinite()&&hi>0&&hi<=15000){val result=mutableListOf(0.0);var v=300.0;while(v<hi){result.add(v);v+=300};result.add(hi);return result}
        return ticks(lo,hi)
    }
    internal fun showCpuTickLabel(ticks:List<Double>,index:Int,plotHeight:Float):Boolean{
        val last=ticks.lastIndex
        return index==0||index!=last-1||(ticks[last]-ticks[index])*plotHeight/(ticks[last]-ticks[0])>=10
    }
    internal fun ticks(lo:Double,hi:Double):List<Double>{
        if(!lo.isFinite()||!hi.isFinite()||hi<=lo)return listOf(0.0,1.0)
        val raw=(hi-lo)/4;val p=10.0.pow(floor(log10(raw)));val ratio=raw/p
        val step=(when{ratio<=1->1.0;ratio<=2->2.0;ratio<=2.5->2.5;ratio<=5->5.0;else->10.0})*p
        val start=floor(lo/step)*step;val end=ceil(hi/step)*step
        return (0..((end-start)/step).roundToInt().coerceIn(1,11)).map{start+it*step}
    }
    private fun wrap(raw:String,maxChars:Int=80,width:Float=535f,size:Float=10f):List<String> {
        val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply{textSize=size;typeface=Typeface.DEFAULT}
        return raw.split('\n').filter{it.isNotBlank()}.flatMap{paragraph->
            val lines=mutableListOf<String>();var remaining=paragraph
            while(remaining.isNotEmpty()){
                val n=minOf(maxChars,paint.breakText(remaining,true,width,null)).coerceAtLeast(1)
                val cut=if(n<remaining.length)remaining.lastIndexOf(' ',n-1).takeIf{it>n/2}?:n else n
                lines.add(remaining.take(cut));remaining=remaining.drop(cut).trimStart()
            };lines
        }.take(100)
    }
    private fun name(context:Context,pkg:String):String=try{context.packageManager.getApplicationLabel(context.packageManager.getApplicationInfo(pkg,0)).toString()}catch(_:Exception){pkg}
    private fun blocks(context:Context,data:Data,appendix:Boolean):List<Block>{
        val item=data.item;val pkg=item.optString("packageName");val label=LocalReports.label(context,item);val version=data.meta.optString("appVersion","").takeIf{it.isNotBlank()&&it!="null"}
        val date=DateFormat.getDateTimeInstance(DateFormat.MEDIUM,DateFormat.SHORT).format(Date(item.optLong("startedAt")))
        val status=item.optString("historyStatus","").replaceFirstChar{it.uppercase()}
        val out=mutableListOf<Block>()
        val warnings=data.warnings()
        if(warnings.isNotEmpty()){
            val lines=warnings.flatMap{wrap(it)}
            out.add(Block(42f+lines.size*14){s,y->s.rect(16f,y,568f,42f+lines.size*14,0xff2b2016.toInt(),16f);s.text("High temperature",32f,y+20,12f,ORANGE,true);lines.forEachIndexed{i,v->s.label(v,32f,y+35+i*14,536f,10f,ORANGE)}})
        }
        val device=data.meta.optString("device","").takeIf{it.isNotBlank()&&it!="null"}
        val soc=data.meta.optString("soc","").takeIf{it.isNotBlank()&&it!="null"}
        val os=data.meta.optString("android","").takeIf{it.isNotBlank()&&it!="null"}
        val custom=item.optString("customName","").isNotBlank()
        val identity=if(custom)label else label+(version?.let{" "+it}?:"")
        val contextLine=listOfNotNull(date,duration(data.end),device).joinToString(" · ")
        val statusLine=listOfNotNull(status,soc,os?.let{"Android "+it}).joinToString(" · ")
        val nameLine=if(custom)name(context,pkg)+(version?.let{" "+it}?:"") else null
        out.add(Block(if(custom)92f else 76f){s,y->
            s.icon(context,pkg,24f,y+12)
            s.label(identity,76f,y+25,500f,20f,INK,true)
            var at=y+43
            if(nameLine!=null){s.label(nameLine,76f,at,500f,11f,MUTED);at+=16}
            s.label(contextLine,76f,at,500f,11f,MUTED)
            s.label(statusLine,76f,at+16,500f,11f,MUTED)
        })
        val summary=data.summary()
        val insightLines=wrap(summary.description,47,342f,15f)
        val heroHeight=maxOf(172f,66f+insightLines.size*20f)
        out.add(Block(heroHeight){s,y->
            s.rect(16f,y,568f,heroHeight,CARD,24f)
            val center=y+heroHeight/2
            val accent=if(summary.hasAverage)0xffb2d780.toInt() else MUTED
            s.ring(110f,center,65f,accent)
            s.text(summary.average,110f,center+5,if(summary.average.length>5)29f else 36f,INK,true,Paint.Align.CENTER)
            s.text("avg FPS",110f,center+26,13f,MUTED,align=Paint.Align.CENTER)
            val top=center-(30f+insightLines.size*20f)/2
            s.label(summary.title,205f,top+20,355f,23f,accent,true)
            insightLines.forEachIndexed{i,v->s.label(v,205f,top+43+i*20,355f,15f,MUTED)}
        })
        out.add(Block(166f){s,y->
            val cards=listOf("PERFORMANCE" to summary.performance,"THERMAL & POWER" to summary.thermal)
            cards.forEachIndexed{i,(title,metrics)->
                val left=16f+i*290f
                s.rect(left,y,278f,166f,CARD,22f)
                s.text(title,left+16,y+25,13f,MUTED,true)
                metrics.forEachIndexed{j,m->
                    val x=left+16+(j%2)*132
                    val top=y+47+(j/2)*60
                    s.label(m.label,x,top,122f,12f,MUTED)
                    s.label(m.value,x,top+23,122f,22f,if(i==0&&m.label=="5% low"&&summary.lowWarning)0xfff5d17f.toInt() else INK,true)
                    s.label(m.unit,x,top+39,122f,10f,MUTED)
                }
            }
        })
        val note=item.optString("note","")
        if(note.isNotBlank())for(group in wrap(note).chunked(26))out.add(Block(32f+group.size*13){s,y->s.rect(16f,y,568f,28f+group.size*13,CARD,9f);s.text("Session note",29f,y+17,12f,INK,true);group.forEachIndexed{i,v->s.label(v,29f,y+31+i*13,540f,10f,MUTED)}})
        for(c in data.primary()){
            val cpuMax=c.series.mapNotNull{it.cpuAxisMax}.maxOrNull()
            val legendRows=ceil(c.series.size/4.0).toInt().coerceAtLeast(1)
            val cpuHeight=cpuMax?.let{74f+legendRows*13f+(axisScale("MHz",0.0,it,true).size-1)*13f}?:0f
            val h=maxOf(200f+maxOf(0,ceil(c.series.size/4.0).toInt()-2)*13f,cpuHeight)
            out.add(Block(h+8){s,y->s.chart(c,y,data.end,h)})
        }
        val obs=data.observations().flatMap{wrap(it)}
        out.add(Block(38f+obs.size*14){s,y->s.rect(16f,y,568f,34f+obs.size*14,CARD,9f);s.text("Performance observations",29f,y+18,13f,MINT,true);obs.forEachIndexed{i,v->s.label(v,29f,y+33+i*14,540f,10f,MUTED)}})
        if(appendix){
            val extra=data.additional()
            if(extra.isNotEmpty())out.add(Block(26f){s,y->s.text("Additional recorded metrics",22f,y+17,14f,MINT,true)})
            for(c in extra){val h=200f+maxOf(0,ceil(c.series.size/4.0).toInt()-2)*13f;out.add(Block(h+8){s,y->s.chart(c,y,data.end,h)})}
            val stat=data.stats
            val fields2=listOf((if(stat==null)"Recent 1% low"else "1% low FPS") to value(item,"low"),"0.1% low FPS" to value(stat,"low01"),"P50 ms" to value(stat,"p50"),"P95 ms" to value(stat,"p95"),"P99 ms" to value(stat,"p99"),"P99.9 ms" to value(stat,"p999"),"Discharged Wh" to value(data.telemetry,"energyWh"),"Charging Wh" to value(data.telemetry,"chargingWh"),"Consumed mAh" to value(data.telemetry,"consumedMah"),"Current coverage ms" to value(data.telemetry,"currentCoverageMs"))
            out.add(Block(139f){s,y->s.rect(16f,y,568f,135f,CARD,9f);s.text("Advanced statistics",29f,y+18,12f,MINT,true);fields2.forEachIndexed{i,(k,v)->val x=29f+i%4*140;s.text(k,x,y+38+i/4*33,9f,MUTED);s.text(fmt(v,2),x,y+53+i/4*33,13f,INK,true)}})
        }
        val info=listOf("FPS and hardware are recorded samples, not guaranteed full device coverage.","Frame-time spikes are bucket peaks. Power draw is positive during discharge, negative during charge.","Jitter is coefficient of variation; 1s FPS uses ≥80% coverage. Slow-tail FPS is a histogram estimate.","A dash indicates unavailable readings. Hardware activity and power are device-wide.")
        out.add(Block(67f){s,y->s.line(20f,y,580f,y,GRID,.7f);info.forEachIndexed{i,v->s.label(v,22f,y+13+i*12,556f,8.5f,MUTED)};s.text("QTools · Gaming Performance Analysis",22f,y+63,9f,MINT,true)})
        return out
    }
    internal fun paginate(heights:List<Float>):List<List<Int>> {
        val pages=mutableListOf<List<Int>>()
        var index=0
        val limit=842f*W/595f-31
        while(index<heights.size){
            var y=if(pages.isEmpty())14f else 42f
            val page=mutableListOf<Int>()
            while(index<heights.size&&y+heights[index]<=limit){
                require(heights[index].isFinite()&&heights[index]>0)
                page.add(index);y+=heights[index]+6;index++
            }
            check(page.isNotEmpty()){"Report block exceeds page height"}
            pages.add(page)
        }
        return pages
    }
    private fun reportHeight(blocks:List<Block>):Float=28f+blocks.sumOf{(it.height+12).toDouble()}.toFloat()
    private fun drawReport(canvas:Canvas,blocks:List<Block>,scale:Float){
        canvas.drawColor(BG);canvas.scale(scale,scale)
        val s=Sheet(canvas);var y=14f
        for(b in blocks){b.draw(s,y);y+=b.height+12}
    }
    fun pdf(context:Context,file:File,item:JSONObject){
        val blocks=blocks(context,Data(item),false)
        val height=reportHeight(blocks)
        val doc=PdfDocument()
        try{
            // One tall vector page: identical logical layout to the long PNG, no page breaks.
            val scale=minOf(2f,14000f/height)
            val page=doc.startPage(PdfDocument.PageInfo.Builder(ceil(W*scale).toInt(),ceil(height*scale).toInt(),1).create())
            try{drawReport(page.canvas,blocks,scale)}finally{doc.finishPage(page)}
            file.outputStream().use{doc.writeTo(it)}
        }finally{doc.close()}
    }
    /** 4× direct rendering, capped at 24 MP and half of available managed heap (ARGB_8888). */
    internal fun pngScale(height:Float,availableBytes:Long):Float{
        val pixels=minOf(23_900_000f,(availableBytes/8f).coerceAtLeast(1f))
        return minOf(4f,sqrt(pixels/(W*height)),14000f/height)
    }
    fun png(context:Context,file:File,item:JSONObject){
        val blocks=blocks(context,Data(item),false)
        val height=reportHeight(blocks)
        val runtime=Runtime.getRuntime()
        val available=(runtime.maxMemory()-(runtime.totalMemory()-runtime.freeMemory())).coerceAtLeast(0L)
        var scale=pngScale(height,available)
        fun allocate()=Bitmap.createBitmap(ceil(W*scale).toInt(),ceil(height*scale).toInt(),Bitmap.Config.ARGB_8888)
        val bmp=try{allocate()}catch(_:OutOfMemoryError){scale*=.65f;allocate()}
        try{
            drawReport(Canvas(bmp),blocks,scale)
            file.outputStream().use{check(bmp.compress(Bitmap.CompressFormat.PNG,100,it))}
        }finally{bmp.recycle()}
    }
}
