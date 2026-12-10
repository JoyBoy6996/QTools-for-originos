package com.qtools.originos

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import org.json.JSONObject
import java.util.Locale

internal object BatteryNotice {
    const val EXTRA="qtools.openBatteryMonitor"
    const val FOREGROUND=7120
    const val LIVE=7124
    const val RETENTION_DAYS=BatteryMath.RETENTION_DAYS
    const val DAY_MS=86400000L
    data class Text(val title:String,val body:String,val wall:Long?=null)
    private fun num(o:JSONObject?,key:String):Double?=o?.optDouble(key,Double.NaN)?.takeIf{it.isFinite()}
    private fun format(v:Double,d:Int=0)=String.format(Locale.US,"%."+d+"f",v)
    private fun time(ms:Double):String{
        if(ms>0&&ms<1000)return "<1s"
        val seconds=(ms/1000).toLong()
        val min=seconds/60
        return if(min>=60)"${min/60}h ${min%60}m" else if(min>0)"${min}m ${seconds%60}s" else "${seconds}s"
    }
    fun describe(raw:JSONObject,session:JSONObject?,eta:Long?=null,reference:Double?=null):Text{
        val level=num(raw,"batteryPercent")?.takeIf{it in 0.0..100.0}
        val temp=num(raw,"batteryC")?.takeIf{it in -30.0..100.0}
        val current=num(raw,"batteryMa")
        val power=num(raw,"batteryPowerW")
        val plugValue=num(raw,"plugged")
        val plugged=plugValue!=null&&plugValue>0
        val status=raw.optString("batteryStatus","").takeIf{it in setOf("Charging","Discharging","Full","Not charging")}
        val title=listOfNotNull(level?.let{format(it)+"%"},temp?.let{format(it,1)+"°C"},status).joinToString(" · ").ifEmpty{"Battery monitoring"}
        val lines=mutableListOf<String>()
        if(current!=null||power!=null)lines.add(listOfNotNull(current?.let{format(it)+" mA"},power?.let{format(it,2)+" W"}).joinToString(" · "))
        if(plugValue!=null&&plugValue>=0&&session!=null&&session.optInt("plugged",-1)==(if(plugged)1 else 0)){
            val on=num(session,"onMs")?.takeIf{it>=0}
            val off=num(session,"offMs")?.takeIf{it>=0}
            val total=if(on!=null&&off!=null)on+off else null
            val start=num(session,"startPct")
            val end=num(session,"endPct")
            if(plugged){
                if(start!=null&&end!=null&&end>=start)lines.add("Charged: +"+format(end-start)+"%")
                if(total!=null)lines.add((if(session.optInt("gapCount")>0)"Recorded connected time: "else "Connected time: ")+time(total))
                if(eta!=null&&eta>0)lines.add("Estimated time to full: ~"+kotlin.math.ceil(eta/60000.0).toLong()+" min")
            }else{
                val covered=num(session,"pctCoverageMs")
                val pctKnown=total!=null&&total>0&&covered!=null&&covered>=total
                fun drain(prefix:String,ms:Double?):String{
                    val d=BatteryMath.drain(ms,num(session,prefix+"Pct"),pctKnown,num(session,prefix+"ChargeMah"),
                        ms!=null&&(num(session,prefix+"ChargeMs")?:-1.0)>=ms,reference)
                    return d.rate?.let{(if(d.source=="counter")"~" else "")+format(it,2)+"%/h"}?:d.reason
                }
                lines.add("Active drain: "+drain("on",on))
                lines.add("Idle drain: "+drain("off",off))
                if(on!=null)lines.add("Screen on: "+time(on)+(if(pctKnown&&on>0)num(session,"onPct")?.let{" ("+format(it)+"%)"}?:"" else ""))
                if(off!=null)lines.add("Screen off: "+time(off)+(if(pctKnown&&off>0)num(session,"offPct")?.let{" ("+format(it)+"%)"}?:"" else ""))
                val sleep=num(session,"sleepMs")?.takeIf{off!=null&&it in 0.0..off}
                if(sleep!=null&&off!=null&&off>=1000){
                    lines.add("Deep sleep: "+time(sleep)+" ("+format(sleep*100/off)+"%)")
                    lines.add("Awake: "+time(off-sleep)+" ("+format((off-sleep)*100/off)+"%)")
                }else{lines.add("Deep sleep: —");lines.add("Awake: —")}
            }
            val gaps=session.optInt("gapCount",0)
            if(gaps>0){
                if(total!=null&&!plugged)lines.add("Recorded duration: "+time(total))
                lines.add("Tracking gaps: "+gaps);num(session,"gapMs")?.let{lines.add("Unrecorded time: "+time(it))}
            }
            if(session.optString("state")=="active")lines.add("Current QTools session")
        }
        return Text(title,lines.joinToString("\n").ifEmpty{"Waiting for battery samples"},num(raw,"wall")?.takeIf{it>0}?.toLong())
    }
    fun sessionSummary(session:JSONObject):String{
        val plugged=session.optInt("plugged",-1)
        val raw=JSONObject().put("plugged",plugged)
        return describe(raw,session).body
    }
    fun build(context:Context,text:Text?,foreground:Boolean):Notification{
        val manager=context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannel(NotificationChannel("qtools_battery_tracking","Battery monitoring",NotificationManager.IMPORTANCE_LOW).apply{setSound(null,null);enableVibration(false);setShowBadge(false)})
        val open=context.packageManager.getLaunchIntentForPackage(context.packageName)?.apply{
            putExtra(EXTRA,true);addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }?.let{PendingIntent.getActivity(context,7120,it,PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)}
        val b=Notification.Builder(context,"qtools_battery_tracking")
            .setSmallIcon(android.R.drawable.ic_lock_idle_charging).setContentTitle(text?.title?:"QTools battery monitor")
            .setContentText(text?.body?.substringBefore('\n')?:"Starting battery monitoring")
            .setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true).setShowWhen(text?.wall!=null)
        text?.wall?.let{b.setWhen(it)}
        if(text!=null)b.setStyle(Notification.BigTextStyle().bigText(text.body))
        if(foreground){
            val stop=PendingIntent.getService(context,7120,Intent(context,BatteryMonitorService::class.java).setAction("stop"),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            b.addAction(Notification.Action.Builder(null,"Stop",stop).build())
        }
        return b.build()
    }
}
