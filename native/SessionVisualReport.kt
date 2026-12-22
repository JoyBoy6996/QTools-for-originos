package com.qtools.originos

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import kotlin.math.*

/** Static portrait rendering of the UI's presentation model. No recording state or source data is changed. */
internal object SessionVisualReport {
    internal data class Dimensions(val width:Int,val height:Int,val scale:Float)
    internal fun pngDimensions(width:Float,height:Float,available:Long,maxScale:Float=3f):Dimensions{
        require(width in 280f..600f&&height.isFinite()&&height>0&&maxScale>0)
        val pixels=minOf(23_900_000.0,available.coerceAtLeast(0)/8.0)
        val scale=minOf(maxScale.toDouble(),sqrt(pixels/(width*height)),24000.0/height)
        check(scale>=.5){"Insufficient memory for a readable long image; use PDF"}
        val w=floor(width*scale).toInt().coerceAtLeast(1)
        val h=floor(height*scale).toInt().coerceAtLeast(1)
        val actual=minOf(w/width,h/height)
        // Ceil only after choosing the uniform scale; never independently stretch either axis.
        return Dimensions(ceil(width*actual).toInt(),ceil(height*actual).toInt(),actual)
    }
    internal fun pageGroups(heights:List<Float>,limit:Float):List<List<Int>>{
        require(limit>32&&heights.all{it.isFinite()&&it>0&&it+44<=limit})
        val result=mutableListOf<List<Int>>();var page=mutableListOf<Int>();var used=32f
        for((i,h) in heights.withIndex()){
            val next=h+(if(page.isEmpty())0f else 12f)
            if(used+next>limit){result.add(page);page=mutableListOf();used=32f}
            if(page.isNotEmpty())used+=12f
            page.add(i);used+=h
        }
        if(page.isNotEmpty())result.add(page)
        return result
    }
    private fun color(v:String):Int{require(v.matches(Regex("#[0-9A-Fa-f]{6}")));return Color.parseColor(v)}
    private fun JSONArray.objects(max:Int):List<JSONObject>{require(length()<=max);return (0 until length()).map{getJSONObject(it)}}
    private fun JSONArray.strings(max:Int):List<String>{require(length()<=max);return (0 until length()).map{getString(it)}}
    private fun number(v:Double):Float{require(v.isFinite()&&v in -100000.0..100000.0);return v.toFloat()}
    private fun frac(v:Double):Float{require(v.isFinite()&&v in 0.0..1.0);return v.toFloat()}
    private data class Block(val height:Float,val draw:(Canvas,Float)->Unit)
    private class Layout(val context:Context,val item:JSONObject,val data:JSONObject,format:String){
        private val customFace=runCatching{AppFontStore.typeface(context,data.optString("fontId",AppFontPolicy.SYSTEM),format=="pdf")}.getOrNull()
        private val regularFace=customFace?.let{Typeface.create(it,Typeface.NORMAL)}
        private val boldFace=customFace?.let{Typeface.create(it,Typeface.BOLD)}
        val width=number(data.getDouble("width")).also{require(it in 280f..600f)}
        private val fontScale=number(data.getDouble("fontScale")).also{require(it in .85f..2f)}
        private val theme=data.getJSONObject("theme")
        val bg=color(theme.getString("bg"))
        private val surface=color(theme.getString("surface"))
        private val ink=color(theme.getString("ink"))
        private val muted=color(theme.getString("muted"))
        private val line=color(theme.getString("line"))
        private val warning=color(theme.getString("warning"))
        private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
        private val cardX=16f
        private val cardW=width-32
        private fun font(size:Float,bold:Boolean=false,scaled:Boolean=true){
            paint.textSize=size*(if(scaled)fontScale else 1f)
            paint.typeface=(if(bold)boldFace else regularFace)?:if(bold)Typeface.create("sans-serif-medium",Typeface.NORMAL)else Typeface.create("sans-serif",Typeface.NORMAL)
        }
        private fun text(canvas:Canvas,s:String,x:Float,y:Float,size:Float,c:Int=ink,bold:Boolean=false,align:Paint.Align=Paint.Align.LEFT,scaled:Boolean=true){
            font(size,bold,scaled);paint.style=Paint.Style.FILL;paint.color=c;paint.textAlign=align
            canvas.drawText(s,x,y,paint);paint.textAlign=Paint.Align.LEFT
        }
        private fun box(canvas:Canvas,x:Float,y:Float,w:Float,h:Float,c:Int,r:Float=0f,stroke:Boolean=false){
            paint.style=if(stroke)Paint.Style.STROKE else Paint.Style.FILL;paint.strokeWidth=.7f;paint.color=c
            canvas.drawRoundRect(RectF(x,y,x+w,y+h),r,r,paint);paint.style=Paint.Style.FILL
        }
        private fun card(canvas:Canvas,x:Float,y:Float,w:Float,h:Float,r:Float=16f){
            box(canvas,x,y,w,h,surface,r)
        }
        private fun rule(canvas:Canvas,x1:Float,y1:Float,x2:Float,y2:Float,c:Int=line,stroke:Float=1f,dash:Boolean=false){
            paint.style=Paint.Style.STROKE;paint.strokeWidth=stroke;paint.color=c
            paint.pathEffect=if(dash)DashPathEffect(floatArrayOf(2f,3f),0f)else null
            canvas.drawLine(x1,y1,x2,y2,paint);paint.pathEffect=null;paint.style=Paint.Style.FILL
        }
        private fun wrap(raw:String,w:Float,size:Float,bold:Boolean=false):List<String>{
            require(raw.length<=12000&&w>0)
            font(size,bold)
            return raw.split('\n').flatMap{paragraph->
                val out=mutableListOf<String>();var rest=paragraph
                while(rest.isNotEmpty()){
                    var count=paint.breakText(rest,true,w,null).coerceAtLeast(1)
                    if(count<rest.length){val space=rest.lastIndexOf(' ',count-1);if(space>0)count=space}
                    if(count<rest.length&&count>0&&Character.isHighSurrogate(rest[count-1]))count=(count-1).coerceAtLeast(1)
                    out.add(rest.take(count));rest=rest.drop(count).trimStart()
                }
                if(out.isEmpty())listOf("")else out
            }
        }
        private data class TextLine(val value:String,val size:Float,val color:Int,val bold:Boolean=false)
        private fun lineBox(t:TextLine):Pair<Float,Float>{
            val normal=(t.size+5)*fontScale
            if(customFace==null)return normal to t.size*fontScale
            font(t.size,t.bold)
            val fm=paint.fontMetrics
            val natural=fm.bottom-fm.top
            val height=maxOf(normal,natural+2*fontScale)
            return height to (-fm.top+(height-natural)/2)
        }
        private fun linesHeight(lines:List<TextLine>)=lines.sumOf{lineBox(it).first.toDouble()}.toFloat()
        private fun lines(canvas:Canvas,lines:List<TextLine>,x:Float,y:Float,align:Paint.Align=Paint.Align.LEFT):Float{
            var at=y
            for(t in lines){val (height,baseline)=lineBox(t);text(canvas,t.value,x,at+baseline,t.size,t.color,t.bold,align);at+=height}
            return at
        }
        private fun textLines(value:String,w:Float,size:Float,c:Int,bold:Boolean=false)=wrap(value,w,size,bold).map{TextLine(it,size,c,bold)}
        private fun warningBlock(value:String):Block{
            val ls=textLines("High temperature",cardW-24,13f,warning,true)+textLines(value,cardW-24,12f,muted)
            val h=24+linesHeight(ls)
            return Block(h){c,y->card(c,cardX,y,cardW,h);lines(c,ls,cardX+12,y+12)}
        }
        private fun heading():Block{
            val h=data.getJSONObject("heading")
            val ls=textLines(h.getString("title"),cardW-64,19f,ink,true)+listOf("subtitle","details","status","cap").mapNotNull{key->h.getString(key).takeIf{it.isNotEmpty()}}.flatMap{textLines(it,cardW-64,12f,muted)}
            val height=maxOf(56f,8+linesHeight(ls))
            return Block(height){c,y->
                try{val icon=context.packageManager.getApplicationIcon(item.getString("packageName"));icon.setBounds(20,(y+4).toInt(),68,(y+52).toInt());icon.draw(c)}
                catch(_:Exception){box(c,20f,y+4,48f,48f,surface,8f);text(c,"Q",44f,y+34,20f,ink,true,Paint.Align.CENTER,false)}
                lines(c,ls,80f,y+4)
            }
        }
        private fun summary():Block{
            val s=data.getJSONObject("summary");val circles=s.getJSONArray("circles").objects(3)
            require(circles.size==3)
            val padding=if(cardW<340)10f else 16f
            val ring=minOf(116f,floor((cardW-2*padding-24)/3)).coerceAtLeast(1f)
            val labels=circles.map{textLines(it.getString("label"),ring+6,12f,muted)}
            val labelH=labels.maxOf{linesHeight(it)}
            val desc=textLines(s.getString("title"),cardW-2*padding,18f,color(s.getString("color")),true)+
                textLines(s.getString("description"),cardW-2*padding,12f,muted)+
                textLines(if(circles[2].getString("value")=="-")"Jitter unavailable"else circles[2].getString("unit"),cardW-2*padding,11f,muted)
            val height=padding*2+ring+6+labelH+24+linesHeight(desc)
            return Block(height){c,y->
                card(c,cardX,y,cardW,height,24f)
                val inner=cardW-2*padding
                for((i,m) in circles.withIndex()){
                    val cx=cardX+padding+inner*(i+.5f)/3;val cy=y+padding+ring/2
                    val co=color(m.getString("color"));paint.color=co;paint.strokeWidth=ring*.05f;paint.style=Paint.Style.STROKE
                    c.drawCircle(cx,cy,ring*.44f,paint);paint.style=Paint.Style.FILL
                    val v=m.getString("value")
                    val size=ring*(if(v.length>6).17f else if(v.length>5).20f else .24f)
                    text(c,v,cx,cy+ring*.08f,size,color(m.optString("valueColor",m.getString("color"))),true,Paint.Align.CENTER,false)
                    lines(c,labels[i],cx,y+padding+ring+6,Paint.Align.CENTER)
                }
                val div=y+padding+ring+6+labelH+12
                rule(c,cardX+padding,div,cardX+cardW-padding,div)
                lines(c,desc,width/2,div+12,Paint.Align.CENTER)
            }
        }
        private data class MetricCell(val lines:List<TextLine>)
        private fun metrics():Block{
            val s=data.getJSONObject("summary")
            val wide=cardW>=318&&fontScale<=1.15
            val cw=if(wide)(cardW-8)/2 else cardW
            val compact=wide&&cardW<430
            val pad=if(compact)10f else 14f
            val gap=if(compact)6f else 12f
            val cellW=(cw-2*pad-gap)/2
            val groups=listOf("PERFORMANCE" to s.getJSONArray("performance").objects(4),"THERMAL & POWER" to s.getJSONArray("thermal").objects(4))
            val titles=groups.map{textLines(it.first,cw-2*pad,12f,muted,true)}
            val cells=groups.map{(_,m)->m.map{
                MetricCell(textLines(it.getString("label"),cellW,12f,muted)+textLines(it.getString("value"),cellW,if(compact)17f else 20f,ink,true)+textLines(it.getString("unit"),cellW,10f,muted))
            }}
            val rowHeights=cells.map{it.chunked(2).map{r->r.maxOf{cell->linesHeight(cell.lines)}}}
            val heights=titles.indices.map{i->2*pad+linesHeight(titles[i])+14+rowHeights[i].sum()+14*(rowHeights[i].size-1).coerceAtLeast(0)}
            val height=if(wide)heights.maxOrNull()!! else heights.sum()+8
            return Block(height){c,y->
                var at=y
                for(i in titles.indices){
                    val x=if(wide)cardX+i*(cw+8)else cardX
                    val h=if(wide)height else heights[i]
                    card(c,x,at,cw,h,22f)
                    var yy=lines(c,titles[i],x+pad,at+pad)+14
                    for((row,group) in cells[i].chunked(2).withIndex()){
                        for((col,cell) in group.withIndex())lines(c,cell.lines,x+pad+col*(cellW+gap),yy)
                        yy+=rowHeights[i][row]+14
                    }
                    if(!wide)at+=h+8
                }
            }
        }
        private fun note(value:String):Block{
            val ls=textLines("Session note",cardW-24,13f,ink,true)+textLines(value,cardW-24,12f,muted)
            val height=24+linesHeight(ls)
            return Block(height){c,y->card(c,cardX,y,cardW,height);lines(c,ls,cardX+12,y+12)}
        }
        private data class Legend(val labels:List<TextLine>,val color:Int,val x:Float,val y:Float,val height:Float)
        private fun chart(ch:JSONObject):Block{
            val inner=cardW-32
            val title=textLines(ch.getString("title"),inner,14f,ink,true)
            val axes=ch.getJSONArray("axes").objects(8)
            val active=ch.getJSONArray("rendered").objects(64)
            val hasPlot=active.isNotEmpty()&&axes.isNotEmpty()
            val plotHeight=number(ch.getDouble("height")).also{require(it in 200f..1500f)}
            val topOffset=16+maxOf(48f,linesHeight(title))+8
            val legends=mutableListOf<Legend>();var lx=0f;var ly=0f;var rowH=0f
            font(12f)
            for(l in ch.getJSONArray("legend").objects(64)){
                val label=l.getString("label").take(150)
                val original=color(l.getString("color"))
                val co=if(l.getBoolean("visible"))original else Color.rgb((Color.red(original)+Color.red(surface))/2,(Color.green(original)+Color.green(surface))/2,(Color.blue(original)+Color.blue(surface))/2)
                font(12f)
                val lw=minOf(inner,paint.measureText(label)+29)
                val labels=textLines(label,(lw-25).coerceAtLeast(12f),12f,co)
                val lh=maxOf(44f,linesHeight(labels)+8)
                if(lx>0&&lx+lw>inner){lx=0f;ly+=rowH+8;rowH=0f}
                legends.add(Legend(labels,co,lx,ly,lh));lx+=lw+8;rowH=maxOf(rowH,lh)
            }
            val legendTop=topOffset+(if(hasPlot)plotHeight else 24f*fontScale)+8
            val footer=listOf("footer","fpsNote","otherScales").mapNotNull{k->ch.getString(k).takeIf{it.isNotEmpty()}}.flatMap{textLines(it,inner,12f,muted)}
            val footerTop=legendTop+(if(legends.isEmpty())0f else ly+rowH)+8
            val height=footerTop+linesHeight(footer)+16
            return Block(height){c,y->
                card(c,cardX,y,cardW,height)
                lines(c,title,cardX+16,y+16)
                if(hasPlot)drawChart(c,ch,axes,active,cardX+16,y+topOffset,inner,plotHeight)
                else text(c,if(legends.isEmpty())"No recorded samples"else "All series hidden",cardX+16,y+topOffset+14,12f,muted)
                for(l in legends){
                    val xx=cardX+16+l.x+4;val yy=y+legendTop+l.y+l.height/2
                    box(c,xx,yy-3.5f,7f,7f,l.color,1f)
                    lines(c,l.labels,xx+13,yy-linesHeight(l.labels)/2)
                }
                lines(c,footer,width/2,y+footerTop,Paint.Align.CENTER)
            }
        }
        private fun drawChart(c:Canvas,ch:JSONObject,axes:List<JSONObject>,active:List<JSONObject>,x:Float,y:Float,w:Float,h:Float){
            val m=ch.getJSONObject("m")
            val left=x+number(m.getDouble("left"));val right=x+w-number(m.getDouble("right"))
            val top=y+number(m.getDouble("top"));val bottom=y+h-number(m.getDouble("bottom"))
            require(right>left&&bottom>top)
            fun px(v:Double)=left+(right-left)*frac(v)
            fun py(v:Double)=top+(bottom-top)*frac(v)
            for((index,a) in axes.take(2).withIndex()){
                for(t in a.getJSONArray("ticks").objects(80)){
                    val yy=py(t.getDouble("at"))
                    if(index==0)rule(c,left,yy,right,yy,line,.7f,true)
                    text(c,t.getString("label"),if(index==0)left-4 else right+4,yy+3,10f,muted,align=if(index==0)Paint.Align.RIGHT else Paint.Align.LEFT,scaled=false)
                }
                text(c,a.getString("unit"),if(index==0)left else right,top-8,10f,muted,align=if(index==0)Paint.Align.LEFT else Paint.Align.RIGHT,scaled=false)
            }
            val labels=ch.getJSONArray("labels").strings(9)
            require(labels.isNotEmpty())
            for((i,label) in labels.withIndex()){
                val xx=left+(right-left)*i/maxOf(1,labels.lastIndex)
                rule(c,xx,top,xx,bottom,line,.5f)
                text(c,label,xx,y+h-10,10f,muted,align=if(i==0)Paint.Align.LEFT else if(i==labels.lastIndex)Paint.Align.RIGHT else Paint.Align.CENTER,scaled=false)
            }
            val spikes=ch.getBoolean("spikes")
            c.save()
            try{
                c.clipRect(left,top,right,bottom)
                for(s in active){
                    val co=color(s.getString("color"));val runs=s.getJSONArray("runs")
                    require(runs.length()<=120000)
                    for(i in 0 until runs.length()){
                        val run=runs.getJSONArray(i);val path=Path()
                        require(run.length()<=120000)
                        for(j in 0 until run.length()){
                            val point=run.getJSONArray(j);require(point.length()==6)
                            val xx=px(point.getDouble(0));val yy=py(point.getDouble(1))
                            if(spikes){
                                val base=py(s.getDouble("base"))
                                box(c,px(point.getDouble(4)),minOf(base,yy),maxOf(.5f,px(point.getDouble(5))-px(point.getDouble(4))),abs(base-yy),co)
                                // Keep the peak visible from the baseline even when the average bar is sub-pixel.
                                rule(c,xx,base,xx,py(point.getDouble(3)),co,1.5f)
                            }else{
                                if(j==0){path.moveTo(xx,yy);paint.color=co;paint.style=Paint.Style.FILL;c.drawCircle(xx,yy,1.4f,paint)}else path.lineTo(xx,yy)
                                if(s.getBoolean("range"))rule(c,xx,py(point.getDouble(2)),xx,py(point.getDouble(3)),co,.7f)
                            }
                        }
                        if(!spikes){paint.color=co;paint.style=Paint.Style.STROKE;paint.strokeWidth=1.4f;paint.strokeJoin=Paint.Join.ROUND;c.drawPath(path,paint);paint.style=Paint.Style.FILL}
                    }
                }
            }finally{c.restore()}
        }
        val blocks:List<Block> = buildList{
            val warningText=data.getString("warning")
            if(warningText.isNotBlank())add(warningBlock(warningText))
            add(heading());add(summary());add(metrics())
            val noteText=data.getString("note")
            if(noteText.isNotBlank())add(note(noteText))
            for(ch in data.getJSONArray("charts").objects(6))add(chart(ch))
        }
        fun height(indices:List<Int> = blocks.indices.toList()):Float=32+indices.sumOf{blocks[it].height.toDouble()}.toFloat()+12*(indices.size-1).coerceAtLeast(0)
        fun draw(c:Canvas,scale:Float,indices:List<Int> = blocks.indices.toList()){
            c.drawColor(bg);c.save()
            try{c.scale(scale,scale);var y=16f;for(i in indices){val b=blocks[i];b.draw(c,y);y+=b.height+12}}
            finally{c.restore()}
        }
    }
    fun write(context:Context,item:JSONObject,format:String,file:File,raw:String){
        require(raw.length in 1..12_000_000&&format in setOf("png","pdf"))
        try{
            val data=JSONObject(raw)
            require(data.getInt("version")==1&&data.getString("sessionId")==item.getString("id")&&data.getLong("startedAt")==item.getLong("startedAt")){"Session changed; reopen report"}
            val layout=Layout(context,item,data,format)
            if(format=="pdf"){
                val scale=2f
                val pages=pageGroups(layout.blocks.map{it.height},7000f)
                val doc=PdfDocument()
                try{
                    for((i,group) in pages.withIndex()){
                        val page=doc.startPage(PdfDocument.PageInfo.Builder(ceil(layout.width*scale).toInt(),ceil(layout.height(group)*scale).toInt(),i+1).create())
                        try{layout.draw(page.canvas,scale,group)}finally{doc.finishPage(page)}
                    }
                    file.outputStream().use{doc.writeTo(it)}
                }finally{doc.close()}
            }else{
                val runtime=Runtime.getRuntime()
                val available=(runtime.maxMemory()-(runtime.totalMemory()-runtime.freeMemory())).coerceAtLeast(0)
                var d=pngDimensions(layout.width,layout.height(),available)
                val bitmap=try{Bitmap.createBitmap(d.width,d.height,Bitmap.Config.ARGB_8888)}
                catch(_:OutOfMemoryError){d=pngDimensions(layout.width,layout.height(),available,d.scale*.65f);Bitmap.createBitmap(d.width,d.height,Bitmap.Config.ARGB_8888)}
                try{layout.draw(Canvas(bitmap),d.scale);file.outputStream().use{check(bitmap.compress(Bitmap.CompressFormat.PNG,100,it)){"PNG encoding failed"}}}
                finally{bitmap.recycle()}
            }
        }catch(e:OutOfMemoryError){throw IOException("Not enough memory to export this report; try PDF",e)}
    }
}
