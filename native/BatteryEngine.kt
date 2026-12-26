package com.qtools.originos

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import org.json.JSONObject

/** Event-driven, app-process tracking. No wake locks, alarms or privileged background queries. */
internal class BatteryEngine private constructor(private val context:Context){
    companion object{
        @Volatile private var instance:BatteryEngine?=null
        fun get(context:Context):BatteryEngine{
            check(QpeProcess.isEngine(context)){"Battery engine must run in the native process"}
            return instance?:synchronized(this){instance?:BatteryEngine(context.applicationContext).also{instance=it}}
        }
    }
    private val thread=HandlerThread("qtools-battery").apply{start()}
    private val handler=Handler(thread.looper)
    private val prefs=context.getSharedPreferences("qtools_battery",Context.MODE_PRIVATE)
    private val store by lazy{BatteryStore(context).also{it.recover()}}
    private val usageCollector by lazy{BatterySessionUsage(context)}
    private val usagePending=HashSet<String>()
    private var lastUsageRequest=Long.MIN_VALUE
    private var lastAutomaticUsage=Long.MIN_VALUE
    private var lastRaw:JSONObject?=null
    private var lastText:BatteryNotice.Text?=null
    private var noticeRaw:JSONObject?=null
    private var service=false
    private var registered=false
    private var id:String?=null
    private var previous:BatteryMath.Sample?=null
    private var started=0L
    private var pendingGap:String?=null
    private val bootCount by lazy{try{android.provider.Settings.Global.getInt(context.contentResolver,"boot_count",-1)}catch(_:Exception){-1}}
    private var lastPrune=0L
    private var error:String?=null
    private var lastNotice=Long.MIN_VALUE
    private var noticeSignature:String?=null
    private val notificationManager get()=context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    private var migrated=false
    private val mode get()=BatteryMath.monitoringMode(prefs.getString("mode","off"))
    private val receiver=object:BroadcastReceiver(){
        override fun onReceive(c:Context,i:Intent){
            if(!registered)return
            safely{capture(i.action!=Intent.ACTION_BATTERY_CHANGED)}
        }
    }
    private val chargingTick=Runnable{safely{capture(true)}}
    fun post(work:()->Unit):Boolean=handler.post{work()}
    private fun safely(work:()->Unit){
        try{work();error=null}catch(e:Exception){
            error=e.message?.take(180)?:"Battery tracking failed"
            handler.removeCallbacks(chargingTick)
            pendingGap="Battery sample or storage failure"
            // Leave the receiver registered: a later real event can recover without waking the device.
            if(registered&&requested()&&lastRaw?.optBoolean("interactive")==true)handler.postDelayed(chargingTick,30000)
            publishNotice(force=true)
        }
    }
    private fun requested()=mode=="continuous"&&service
    private fun reconcile(){
        if(requested()&&!registered){
            store.recover()
            val filter=IntentFilter().apply{
                addAction(Intent.ACTION_BATTERY_CHANGED);addAction(Intent.ACTION_SCREEN_ON);addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_POWER_CONNECTED);addAction(Intent.ACTION_POWER_DISCONNECTED)
            }
            @Suppress("DEPRECATION")
            if(Build.VERSION.SDK_INT>=33)context.registerReceiver(receiver,filter,null,handler,Context.RECEIVER_NOT_EXPORTED)
            else context.registerReceiver(receiver,filter,null,handler)
            registered=true;capture(true)
        }else if(!requested()&&registered){
            try{if(id!=null&&previous!=null)capture(true)}catch(e:Exception){pendingGap="Final battery sample unavailable";throw e}finally{
                registered=false;handler.removeCallbacks(chargingTick)
                try{context.unregisterReceiver(receiver)}catch(_:Exception){}
                id?.let{if(mode=="off")finishSession(it,false,true)else store.pause(it,"Service stopped")};id=null;previous=null;pendingGap=null
                if(mode=="off")store.abandonRecovery()
                lastText=null;noticeRaw=null
            }
        }
    }
    private fun maintenance(){
        if(!migrated){
            prefs.edit().putString("mode",mode).remove("overlay").remove("referenceMah").remove("notification").remove("retention").remove("chargeAlert").remove("lowAlert").remove("tempAlert").remove("chargeLimit").remove("lowLimit").remove("tempLimit").apply()
            try{for(code in 7121..7123)notificationManager.cancel(code)
                if(Build.VERSION.SDK_INT>=26)notificationManager.deleteNotificationChannel("qtools_battery_alerts")
            }catch(_:Exception){}
            migrated=true
        }
        val now=android.os.SystemClock.elapsedRealtime()
        if(lastPrune==0L||now-lastPrune>=BatteryNotice.DAY_MS){store.prune();lastPrune=now}
    }
    fun setVisible(value:Boolean){if(value)maintenance()}
    fun setService(value:Boolean){post{if(service==value&&registered==requested())return@post;service=value;safely{reconcile();publishNotice(force=true)}}}
    fun stopServiceTracking(done:()->Unit){post{try{config(JSONObject().put("mode","off").put("overlay",false))}catch(_:Exception){}finally{done()}}}
    fun config(raw:JSONObject){
        val requestedMode=raw.optString("mode",mode);require(requestedMode in setOf("off","efficient","continuous","manual"))
        val next=BatteryMath.monitoringMode(requestedMode)
        check(prefs.edit().putString("mode",next).remove("referenceMah").remove("notification").remove("overlay").commit()){"Cannot save battery preferences"}
        safely{maintenance();reconcile();if(next=="off")store.abandonRecovery();if(requested()&&registered&&(id==null||pendingGap!=null))capture(true);publishNotice(force=true)}
        check(error==null){error?:"Cannot start battery tracking"}
    }
    private fun parse(j:JSONObject):BatteryMath.Sample?{
        val plugged=j.optInt("plugged",-1);val on=j.opt("interactive") as? Boolean?:return null
        if(plugged<0)return null
        fun num(k:String)=j.optDouble(k,Double.NaN).takeIf{it.isFinite()}
        return BatteryMath.Sample(j.getLong("sampledAt"),j.getLong("uptime"),j.getLong("wall"),j.optInt("batteryPercent",-1).takeIf{it in 0..100},
            num("batteryChargeMah")?.takeIf{it in 0.0..30000.0},num("batteryPowerW")?.takeIf{kotlin.math.abs(it)<=300},num("batteryC")?.takeIf{it in -30.0..100.0},plugged>0,on)
    }
    private fun schedule(s:BatteryMath.Sample){
        handler.removeCallbacks(chargingTick)
        // Handler delays use uptime, and never wake a sleeping device.
        BatteryMath.refreshDelay(s.on,registered)?.let{handler.postDelayed(chargingTick,it)}
    }
    private fun beginSession(s:BatteryMath.Sample):String{
        val key=store.begin(s,bootCount)
        return key
    }
    private fun finishSession(key:String,complete:Boolean,stopped:Boolean=false){
        store.finish(key,complete,stopped)
        try{
            if((complete||stopped)&&pendingGap==null)requestUsage(key,true)
            else store.saveUsage(key,"result",store.usage(key,"result")?:SessionUsageMath.unavailable("Tracking interrupted"),true)
        }catch(_:Exception){}
    }
    private fun requestUsage(key:String,final:Boolean):Boolean{
        val session=store.session(key)?:return false
        if(session.optInt("plugged")!=0||pendingGap!=null)return false
        if(final&&session.optLong("onMs")+session.optLong("offMs")<60_000){store.saveUsage(key,"baseline",null);return false}
        val baseline=store.usage(key,"baseline")
        if(final&&baseline==null)return false
        if(!final){
            if(session.optString("state")!="active"||id!=key||usagePending.contains(key))return false
            val now=android.os.SystemClock.elapsedRealtime()
            if(lastUsageRequest!=Long.MIN_VALUE&&now-lastUsageRequest<60_000)return false
            lastUsageRequest=now
            usagePending.add(key)
        }
        val queued=usageCollector.collect{data->post{
            if(!final)usagePending.remove(key)
            try{
                val current=store.session(key)?:return@post
                val state=current.optString("state")
                if((final&&state in setOf("completed","stopped"))||(!final&&state=="active"&&id==key&&pendingGap==null)){
                    val result=if(data==null)SessionUsageMath.unavailable("Connect Domain or Shizuku for battery accounting")
                        else if(baseline==null){
                            if(SessionUsageMath.partialBaseline(data,current))store.saveUsage(key,"baseline",data)
                            SessionUsageMath.unavailable("Collecting app usage from the first available snapshot")
                        }else{
                            val compared=SessionUsageMath.compare(baseline,data,current,final)
                            if(!final&&SessionUsageMath.shouldRebase(baseline,data,current,compared))
                                store.saveUsage(key,"baseline",data)
                            compared
                        }
                    // Retain a previously valid partial snapshot if final accounting failed.
                    val prior=store.usage(key,"result")
                    if(result.optString("status")=="ready"||prior?.optString("status")!="ready")store.saveUsage(key,"result",result,final)
                    else if(final)store.saveUsage(key,"baseline",null)
                }
            }catch(_:Exception){}
        }}
        if(!queued&&!final)usagePending.remove(key)
        if(!queued&&final)store.saveUsage(key,"baseline",null)
        return queued
    }
    fun refreshSessionUsage(key:String):Boolean=requestUsage(key,false)
    private fun capture(force:Boolean){
        val raw=BatteryReadings.read(context);lastRaw=raw
        val s=parse(raw)?:error("Battery state unavailable")
        val old=previous
        if(old==null||id==null){
            val resumed=store.resume(s,bootCount)
            if(resumed!=null){id=resumed.first;started=resumed.second}
            else{id=beginSession(s);started=s.elapsed}
            previous=s;pendingGap=null;schedule(s)
            lastAutomaticUsage=Long.MIN_VALUE;lastUsageRequest=Long.MIN_VALUE
        }
        else if(old.plugged!=s.plugged){
            // Close the old interval at the measured transition, without power integration.
            val boundary=if(pendingGap==null)BatteryMath.plugBoundary(old,s)else null
            if(boundary!=null)store.advance(id!!,boundary.first,boundary.second,s.elapsed-started)
            finishSession(id!!,boundary!=null);id=beginSession(s);started=s.elapsed;previous=s;pendingGap=null;schedule(s);lastAutomaticUsage=Long.MIN_VALUE;lastUsageRequest=Long.MIN_VALUE
        }else{
            val changed=old.level!=s.level||old.on!=s.on
            val elapsed=s.elapsed-old.elapsed
            if(changed||force||pendingGap!=null||elapsed>=30000&&s.on){
                if(elapsed>0){
                    val d=if(pendingGap==null)BatteryMath.recordedDelta(old,s)else null
                    if(d==null)store.gap(id!!,s,s.elapsed-started,elapsed,pendingGap?:BatteryMath.gapReason(old,s))
                    else store.advance(id!!,s,d,s.elapsed-started)
                    previous=s;pendingGap=null
                }
                schedule(s)
            }
        }
        // Opportunistic checkpoints on existing events only; never wake the device.
        if(!s.plugged&&(lastAutomaticUsage==Long.MIN_VALUE||(s.on&&s.elapsed-lastAutomaticUsage>=300_000))){
            lastAutomaticUsage=s.elapsed
            id?.let{requestUsage(it,false)}
        }
        maintenance()
        publishNotice(raw,old==null||old.plugged!=s.plugged||old.level!=s.level||old.on!=s.on)
    }
    private fun publishNotice(raw:JSONObject?=null,force:Boolean=false){
        // Never let notification failures interrupt battery history.
        try{
            val rich=registered&&mode=="continuous"&&service&&id!=null&&pendingGap==null
            if(!rich)notificationManager.cancel(BatteryNotice.LIVE)
            if(!service&&!rich){noticeSignature=null;lastNotice=Long.MIN_VALUE;lastText=null;return}
            val now=android.os.SystemClock.elapsedRealtime()
            if(!force&&lastNotice!=Long.MIN_VALUE&&now-lastNotice<30000)return
            val sample=if(rich)raw?:lastRaw else null
            val row=if(rich)id?.let{store.session(it)}else null
            val eta=if(sample!=null&&row?.optInt("plugged")==1&&row.optInt("gapCount")==0&&sample.optString("batteryStatus")=="Charging")id?.let{store.chargeEta(it,sample.optInt("batteryPercent",-1))}else null
            val text=sample?.let{BatteryNotice.describe(it,row,eta)}?:if(error!=null||pendingGap!=null)BatteryNotice.Text("Battery monitoring","Tracking interrupted · waiting for a valid reading")else null
            val signature=service.toString()+":"+text?.title+":"+text?.body
            if(signature==noticeSignature&&!force)return
            if(service)notificationManager.cancel(BatteryNotice.LIVE)
            val allowed=Build.VERSION.SDK_INT<33||context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)==PackageManager.PERMISSION_GRANTED
            if(service||allowed)notificationManager.notify(if(service)BatteryNotice.FOREGROUND else BatteryNotice.LIVE,BatteryNotice.build(context,text,service))
            noticeSignature=signature;lastNotice=now;lastText=text;noticeRaw=sample
        }catch(_:Exception){}
    }
    fun snapshot():JSONObject{
        val raw=if(registered)noticeRaw?:lastRaw?:BatteryReadings.read(context,200)else BatteryReadings.read(context,200)
        val options=JSONObject().put("mode",mode)
        val notice=lastText?.let{JSONObject().put("title",it.title).put("body",it.body)}
        return JSONObject().put("live",raw).put("options",options).put("tracking",registered&&id!=null&&error==null&&pendingGap==null)
            .put("service",service).put("notice",notice?:JSONObject.NULL)
            .put("notificationsAllowed",notificationManager.areNotificationsEnabled()&&(Build.VERSION.SDK_INT<26||notificationManager.getNotificationChannel("qtools_battery_tracking")?.importance!=NotificationManager.IMPORTANCE_NONE))
            .put("error",if(error==null&&pendingGap==null)JSONObject.NULL else "Tracking interrupted. Waiting for a valid battery reading.")
    }
    fun history(plugged:Boolean,selected:String?):JSONObject{
        maintenance()
        return store.history(plugged,selected,0)
    }
    fun period(key:String):JSONObject{
        require(key in setOf("today","24h","7d","30d"))
        val now=System.currentTimeMillis()
        val cutoff=when(key){
            "today"->java.util.Calendar.getInstance().apply{set(java.util.Calendar.HOUR_OF_DAY,0);set(java.util.Calendar.MINUTE,0);set(java.util.Calendar.SECOND,0);set(java.util.Calendar.MILLISECOND,0)}.timeInMillis
            "24h"->now-86400000L
            "7d"->now-7*86400000L
            else->now-30*86400000L
        }
        return store.period(cutoff,now)
    }
    fun backup():java.io.File{
        check(!registered){"Disable tracking before backing up history"}
        val file=java.io.File(java.io.File(context.cacheDir,"session_exports").apply{mkdirs()},"Battery_history_"+java.util.UUID.randomUUID().toString().take(8)+".json")
        try{store.backup(file);return file}catch(e:Exception){file.delete();throw e}
    }
    fun restore(uri:android.net.Uri):Int{
        check(!registered){"Disable tracking before restoring history"}
        val out=java.io.ByteArrayOutputStream()
        context.contentResolver.openInputStream(uri)?.use{input->
            val b=ByteArray(8192)
            while(true){val n=input.read(b);if(n<0)break;require(out.size()+n<=20*1024*1024){"Backup exceeds 20.97 MB"};out.write(b,0,n)}
        }?:error("Cannot open backup")
        return store.restore(JSONObject(out.toString("UTF-8"))).also{store.prune()}
    }
    fun estimates()=store.estimates()
    fun health()=JSONObject().put("estimates",store.estimates()).put("throughput",store.throughput())
    fun clear(){check(!registered){"Disable tracking before clearing history"};store.clear()}
    fun export(id:String,format:String):java.io.File{
        val session=store.session(id)?:error("Session unavailable")
        require(format in setOf("json","csv","pdf"))
        val dir=java.io.File(context.cacheDir,"session_exports").apply{mkdirs()}
        val file=java.io.File(dir,"Battery_"+java.util.UUID.randomUUID().toString().take(8)+"."+format)
        try{
            when(format){
                "json"->file.bufferedWriter().use{w->
                    w.write("{\"version\":1,\"session\":");w.write(session.toString());w.write(",\"points\":[")
                    var first=true;store.exportRows(id){if(!first)w.write(",");first=false;w.write(it.toString())};w.write("]}")
                }
                "csv"->file.bufferedWriter().use{w->
                    val fields=listOf("elapsed","wall","level","watts","temp","screenOn")
                    w.appendLine(fields.joinToString(","));store.exportRows(id){r->w.appendLine(fields.joinToString(","){k->if(r.isNull(k))""else r.get(k).toString()})}
                }
                else->{
                    val pdf=android.graphics.pdf.PdfDocument()
                    try{
                        val page=pdf.startPage(android.graphics.pdf.PdfDocument.PageInfo.Builder(595,842,1).create())
                        val paint=android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply{color=android.graphics.Color.BLACK;textSize=18f}
                        page.canvas.drawText("QTools · Battery session",32f,42f,paint);paint.textSize=12f
                        var y=74f
                        for(k in listOf("state","startPct","endPct","onMs","offMs","sleepMs","chargeMah","energyWh","powerMs","peakW","tempMax","estimate")){
                            page.canvas.drawText(k+": "+(if(session.isNull(k))"Unavailable"else session.get(k).toString()),32f,y,paint);y+=24f
                        }
                        page.canvas.drawText("Energy reflects sampled coverage only.",32f,y+12,paint)
                        pdf.finishPage(page);file.outputStream().use{pdf.writeTo(it)}
                    }finally{pdf.close()}
                }
            }
            return file
        }catch(e:Exception){file.delete();throw e}
    }
}
