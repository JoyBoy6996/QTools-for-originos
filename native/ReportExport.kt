package com.qtools.originos

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.pdf.PdfDocument
import org.json.JSONObject
import org.json.JSONArray
import java.io.File
import java.util.Locale
import java.util.UUID

/** Local exports. Files are scoped to the export cache and shared via FileProvider. */
internal object ReportExport {
    private fun num(v:Double)=if(v.isFinite()) String.format(Locale.US,"%.2f",v) else "—"
    private fun csv(v:Any?):String {
        val s=if(v==null||v==JSONObject.NULL) "" else v.toString()
        // Avoid spreadsheet formula execution for user notes or labels.
        val safe=if(v is String&&s.trimStart().firstOrNull() in listOf('=','+','-','@','\t','\r','\n')) "'"+s else s
        return "\""+safe.replace("\"","\"\"")+"\""
    }
    fun write(context:Context,item:JSONObject,format:String):File{
        require(format in setOf("json","csv","pdf","png"))
        val dir=File(context.cacheDir,"session_exports").apply { mkdirs() }
        dir.listFiles()?.filter { System.currentTimeMillis()-it.lastModified()>24*3600000L }?.forEach { it.delete() }
        val file=File(dir,"QTools-"+UUID.randomUUID().toString().take(12)+"."+format)
        try {
            when(format){
                "json"->file.writeText(item.toString(2))
                "csv"->file.bufferedWriter().use { w->
                    fun row(vararg v:Any?){w.appendLine(v.joinToString(","){csv(it)})}
                    row("record_type","metric","start_ms","end_ms","average","minimum","maximum","count","value")
                    for(key in listOf("id","packageName","startedAt","updatedAt","recordingElapsedMs","observedMs","historyStatus","note","average","minimum","maximum","low","frames"))row("summary",key,null,null,null,null,null,null,item.opt(key))
                    val stats=item.optJSONObject("frameStatistics")
                    if(stats!=null)for(k in stats.keys())row("frame_statistics",k,null,null,null,null,null,null,stats.opt(k))
                    val points=item.optJSONArray("points")?:JSONArray()
                    val fpsWidth=item.optLong("bucketMs",1000).coerceAtLeast(1)
                    val elapsed=item.optLong("recordingElapsedMs",Long.MAX_VALUE)
                    for(i in 0 until points.length()){
                        val p=points.getJSONObject(i);val index=(p.optDouble("ms",0.0)/fpsWidth).toLong()
                        row("timeline","fps",index*fpsWidth,minOf(elapsed,(index+1)*fpsWidth),p.opt("fps"),null,null,p.opt("count"),p.opt("observedMs"))
                        row("timeline","frame_interval_ms",index*fpsWidth,minOf(elapsed,(index+1)*fpsWidth),if(p.optDouble("fps",0.0)>0)1000/p.getDouble("fps") else null,p.opt("minMs"),p.opt("peakMs"),p.opt("count"),null)
                    }
                    val telemetry=item.optJSONObject("telemetry")
                    if(telemetry!=null){
                        val width=telemetry.optLong("bucketMs",500)
                        val series=telemetry.optJSONObject("series")?:JSONObject()
                        for(k in series.keys()){
                            val track=series.getJSONObject(k);val samples=track.getJSONArray("points")
                            row("hardware_summary",k,null,null,track.opt("avg"),track.opt("min"),track.opt("max"),track.opt("count"),track.opt("sources"))
                            for(i in 0 until samples.length()){
                                val p=samples.getJSONArray(i);val at=p.getLong(0)*width
                                row("hardware",k,at,minOf(elapsed,at+width),p.getDouble(1),p.getDouble(2),p.getDouble(3),p.getLong(4),null)
                            }
                        }
                        for(k in listOf("energyWh","averageDischargeW","dischargeMs","powerCoverageMs","receivedBytes","sentBytes","metadata","clusters","appEvents","failedReads","discardedSamples"))row("telemetry",k,null,null,null,null,null,null,telemetry.opt(k))
                    }
                    row("metadata","appStats",null,null,null,null,null,null,item.opt("appStats"))
                }
                "pdf"->writePdf(file,item)
                "png"->writePng(file,item)
            }
            return file
        }catch(e:Exception){file.delete();throw e}
    }
    private class Sheet(private val canvas:Canvas,private val width:Float){
        private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
        fun text(value:String,x:Float,y:Float,size:Float=12f,color:Int=Color.BLACK,bold:Boolean=false){
            paint.color=color;paint.textSize=size;paint.style=Paint.Style.FILL
            paint.typeface=if(bold)android.graphics.Typeface.DEFAULT_BOLD else android.graphics.Typeface.DEFAULT
            canvas.drawText(value,x,y,paint)
        }
        fun wrapped(value:String,y:Float,size:Float=11f,maxLines:Int=5):Float{
            paint.textSize=size;paint.typeface=android.graphics.Typeface.DEFAULT
            var lineY=y;var lines=0
            for(paragraph in value.split('\n')){
                var remaining=paragraph
                do{
                    if(lines>=maxLines)return lineY
                    val n=paint.breakText(remaining,true,width-64,null).coerceAtLeast(1)
                    val part=remaining.take(n)
                    text(part,32f,lineY,size);lineY+=size+5;lines++
                    remaining=remaining.drop(n)
                }while(remaining.isNotEmpty())
            }
            return lineY
        }
        fun line(x1:Float,y1:Float,x2:Float,y2:Float,color:Int=0xffcccccc.toInt(),stroke:Float=1f){
            paint.color=color;paint.strokeWidth=stroke;paint.style=Paint.Style.STROKE;canvas.drawLine(x1,y1,x2,y2,paint)
        }
        fun chart(title:String,points:List<Triple<Long,Double,Double>>,elapsed:Long,bucket:Long,y:Float,height:Float=122f){
            text(title.take(75),32f,y,12f,Color.BLACK,true)
            if(points.isEmpty()){text("No samples",32f,y+18);return}
            val left=48f;val right=width-32;val top=y+18;val bottom=y+height
            val min=minOf(0.0,points.minOf { minOf(it.second,it.third) });val max=maxOf(min+1,points.maxOf { maxOf(it.second,it.third) })
            fun x(t:Long)=left+(right-left)*(t.toDouble()/elapsed.coerceAtLeast(1)).coerceIn(0.0,1.0).toFloat()
            fun py(v:Double)=bottom-(bottom-top)*((v-min)/(max-min)).coerceIn(0.0,1.0).toFloat()
            for(i in 0..4){val yy=top+(bottom-top)*i/4;line(left,yy,right,yy);text(num(max-(max-min)*i/4),3f,yy+3,8f)}
            var prev:Triple<Long,Double,Double>?=null
            for(p in points){
                val old=prev
                if(old!=null&&p.first-old.first<=bucket*1.5)line(x(old.first),py(old.second),x(p.first),py(p.second),0xff1565a6.toInt(),1.6f)
                line(x(p.first),py(p.second),x(p.first),py(p.third),0xff8a4b08.toInt(),1f)
                paint.style=Paint.Style.FILL;paint.color=0xff1565a6.toInt();canvas.drawCircle(x(p.first),py(p.second),1.5f,paint)
                prev=p
            }
            text("0",left,bottom+12,9f);text(num(elapsed/1000.0)+" s",right-58,bottom+12,9f)
        }
    }
    private fun summary(sheet:Sheet,item:JSONObject):Float{
        val t=item.optJSONObject("telemetry");val meta=t?.optJSONObject("metadata");val stats=item.optJSONObject("frameStatistics")
        sheet.text("QTools · Performance report",32f,44f,23f,Color.BLACK,true)
        var y=sheet.wrapped(item.optString("packageName","Session")+" · "+item.optString("historyStatus"),68f,14f,2)
        y=sheet.wrapped(java.util.Date(item.optLong("startedAt")).toString()+" · "+num(item.optDouble("recordingElapsedMs",Double.NaN)/1000)+" s",y,10f,2)
        sheet.text(num(item.optDouble("average"))+" FPS average",32f,y+20,30f,Color.BLACK,true);y+=45
        for((label,v) in listOf("Minimum interval FPS" to item.optDouble("minimum"),"Maximum interval FPS" to item.optDouble("maximum"),"1% low FPS" to item.optDouble("low"),"5% low FPS" to (stats?.optDouble("low5")?:Double.NaN),"0.1% low FPS" to (stats?.optDouble("low01")?:Double.NaN),"P99 frame interval ms" to (stats?.optDouble("p99")?:Double.NaN),"Average discharge W" to (t?.optDouble("averageDischargeW")?:Double.NaN),"Estimated discharged Wh" to (t?.optDouble("energyWh")?:Double.NaN))){
            sheet.text(label+": "+num(v),32f,y);y+=19
        }
        if(meta!=null)y=sheet.wrapped("Device: "+meta.optString("device")+" / "+meta.optString("soc")+" / Android "+meta.optString("android")+" / app "+meta.optString("appVersion","—"),y,11f,3)
        y=sheet.wrapped("Notes: "+item.optString("note","").ifBlank{"None"},y,11f,5)
        return sheet.wrapped("Measured presentation intervals; device-wide hardware readings. Missing samples are excluded. Full-session lows/percentiles use a bounded histogram in v2; legacy lows use recent intervals.",y,10f,4)
    }
    private fun fpsPoints(item:JSONObject):List<Triple<Long,Double,Double>>{
        val a=item.optJSONArray("points")?:JSONArray()
        return (0 until a.length()).mapNotNull { i->val p=a.optJSONObject(i)?:return@mapNotNull null;val v=p.optDouble("fps");if(v.isFinite())Triple(p.optLong("ms"),v,v)else null }
    }
    private fun writePdf(file:File,item:JSONObject){
        val doc=PdfDocument()
        try{
            var index=1
            fun page(body:(Sheet)->Unit){
                val p=doc.startPage(PdfDocument.PageInfo.Builder(595,842,index++).create())
                try{p.canvas.drawColor(Color.WHITE);body(Sheet(p.canvas,595f))}finally{doc.finishPage(p)}
            }
            val elapsed=item.optLong("recordingElapsedMs",item.optDouble("observedMs",0.0).toLong()).coerceAtLeast(1)
            page { sheet->val y=summary(sheet,item);sheet.chart("FPS timeline",fpsPoints(item),elapsed,item.optLong("bucketMs",1000),minOf(y+15,620f),115f) }
            val t=item.optJSONObject("telemetry");val series=t?.optJSONObject("series")?:JSONObject();val bucket=t?.optLong("bucketMs",500)?:500
            val keys=series.keys().asSequence().toList()
            for(group in keys.chunked(4))page { sheet->
                sheet.text("Recorded hardware · "+(index-1),32f,35f,19f,Color.BLACK,true)
                group.forEachIndexed { i,k->
                    val track=series.getJSONObject(k);val a=track.getJSONArray("points")
                    val points=(0 until a.length()).map { j->val p=a.getJSONArray(j);Triple(minOf(elapsed,p.getLong(0)*bucket+bucket/2),p.getDouble(1),p.getDouble(3)) }
                    val y=65f+i*190
                    sheet.chart(k+" · avg "+num(track.optDouble("avg"))+" / min "+num(track.optDouble("min"))+" / max "+num(track.optDouble("max")),points,elapsed,bucket,y,135f)
                }
            }
            file.outputStream().use { doc.writeTo(it) }
        }finally{doc.close()}
    }
    private fun writePng(file:File,item:JSONObject){
        val bitmap=Bitmap.createBitmap(900,1240,Bitmap.Config.ARGB_8888)
        try{
            val canvas=Canvas(bitmap);canvas.drawColor(Color.WHITE);canvas.scale(1.5f,1.5f)
            val sheet=Sheet(canvas,600f);val y=summary(sheet,item)
            val elapsed=item.optLong("recordingElapsedMs",item.optDouble("observedMs",0.0).toLong()).coerceAtLeast(1)
            sheet.chart("FPS timeline",fpsPoints(item),elapsed,item.optLong("bucketMs",1000),minOf(y+15,620f),115f)
            file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG,100,it)) }
        }finally{bitmap.recycle()}
    }
}
