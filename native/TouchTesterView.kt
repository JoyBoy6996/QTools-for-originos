package com.qtools.originos

import android.graphics.Color
import android.view.Gravity
import android.view.MotionEvent
import android.widget.TextView
import com.facebook.react.uimanager.SimpleViewManager
import com.facebook.react.uimanager.ThemedReactContext
import com.facebook.react.uimanager.annotations.ReactProp
import java.util.Locale

/** Measures only MOVE events delivered to this view, including batched history. */
class TouchTesterView(context:ThemedReactContext):TextView(context){
    private val baseline=mutableListOf<Double>()
    private val optimized=mutableListOf<Double>()
    private var phase="baseline"
    private var resetToken=0
    private var tracking=false
    private var first=0L
    private var last=0L
    private var count=0
    private var latest="Swipe continuously for at least one second."
    init{
        setTextColor(Color.WHITE)
        setBackgroundColor(Color.rgb(27,43,43))
        gravity=Gravity.CENTER
        textSize=15f
        val pad=(16*resources.displayMetrics.density).toInt()
        setPadding(pad,pad,pad,pad)
        isClickable=true
        render()
    }
    fun phase(value:String?){
        val next=if(value=="optimized")"optimized" else "baseline"
        if(next!=phase){phase=next;tracking=false;latest="Swipe continuously for at least one second.";render()}
    }
    fun reset(value:Int){
        if(resetToken!=value){resetToken=value;tracking=false;baseline.clear();optimized.clear();latest="Measurements cleared.";render()}
    }
    private fun median(values:List<Double>):String{
        if(values.isEmpty())return "—"
        val sorted=values.sorted();val n=sorted.size
        val m=if(n%2==0)(sorted[n/2-1]+sorted[n/2])/2 else sorted[n/2]
        return String.format(Locale.US,"%.1f",m)
    }
    private fun render(){
        text=latest+"\n\n"+(if(phase=="baseline")"Baseline" else "Optimized")+" trial\n"+
            "Baseline: "+median(baseline)+" samples/s ("+baseline.size+"/5)\n"+
            "Optimized: "+median(optimized)+" samples/s ("+optimized.size+"/5)"
    }
    private fun sample(time:Long){
        if(count==0)first=time
        if(count>0&&time<last){tracking=false;return}
        last=time;count++
    }
    override fun onTouchEvent(e:MotionEvent):Boolean{
        when(e.actionMasked){
            MotionEvent.ACTION_DOWN->{parent?.requestDisallowInterceptTouchEvent(true);count=0;first=0;last=0;tracking=true}
            MotionEvent.ACTION_POINTER_DOWN->tracking=false
            MotionEvent.ACTION_MOVE->if(tracking&&e.pointerCount==1){
                for(i in 0 until e.historySize)if(tracking)sample(e.getHistoricalEventTime(i))
                if(tracking)sample(e.eventTime)
            }else tracking=false
            MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL->{
                parent?.requestDisallowInterceptTouchEvent(false)
                val span=last-first
                if(tracking&&e.actionMasked==MotionEvent.ACTION_UP&&count>=2&&span>=1000){
                    val rate=1000.0*(count-1)/span
                    val values=if(phase=="baseline")baseline else optimized
                    if(values.size==5)values.removeAt(0)
                    values.add(rate)
                    latest=String.format(Locale.US,"%.1f delivered samples/s\nAverage interval %.2f ms\n%d MOVE samples",rate,span.toDouble()/(count-1),count)
                }else latest="Try a continuous single-finger swipe for at least one second."
                tracking=false;render()
                if(e.actionMasked==MotionEvent.ACTION_UP)performClick()
            }
        }
        return true
    }
    override fun performClick():Boolean=super.performClick()
}
class TouchTesterManager:SimpleViewManager<TouchTesterView>(){
    override fun getName()="QToolsTouchTester"
    override fun createViewInstance(reactContext:ThemedReactContext)=TouchTesterView(reactContext)
    @ReactProp(name="phase") fun setPhase(view:TouchTesterView,value:String?){view.phase(value)}
    @ReactProp(name="resetToken",defaultInt=0) fun setResetToken(view:TouchTesterView,value:Int){view.reset(value)}
}
