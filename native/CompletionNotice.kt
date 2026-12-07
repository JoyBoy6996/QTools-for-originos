package com.qtools.originos

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import org.json.JSONObject
import java.util.Locale

internal object CompletionNotice {
    const val EXTRA="qtools_completed_session"
    private const val CHANNEL="qtools_completed"
    fun post(context:Context,item:JSONObject){
        // Called only after the completed row has been committed; never interfere with recording.
        try{
            val prefs=context.getSharedPreferences("qtools_ui",Context.MODE_PRIVATE)
            val settings=JSONObject(prefs.getString("quality","{}")?:"{}")
            if(!settings.optBoolean("recordingNotifications",true))return
            val manager=context.getSystemService(NotificationManager::class.java)?:return
            if(!manager.areNotificationsEnabled())return
            val id=item.optString("id");if(id.isBlank())return
            manager.createNotificationChannel(NotificationChannel(CHANNEL,"Completed recordings",NotificationManager.IMPORTANCE_LOW))
            val intent=Intent(context,MainActivity::class.java).setAction("com.qtools.OPEN_SESSION")
                .setData(Uri.parse("qtools-session://completed/"+Uri.encode(id)))
                .putExtra(EXTRA,id).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            val pending=PendingIntent.getActivity(context,0,intent,PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val label=LocalReports.label(context,item)
            fun metric(name:String,v:Double,suffix:String):String?=if(v.isFinite())name+" "+String.format(Locale.US,"%.1f",v)+suffix else null
            val elapsed=item.optLong("recordingElapsedMs",0).coerceAtLeast(0)/1000
            val info=label+" · "+(elapsed/60)+"m "+(elapsed%60)+"s"
            val stats=item.optJSONObject("frameStatistics")
            val telemetry=item.optJSONObject("telemetry")
            val detail=listOfNotNull(metric("Avg",item.optDouble("average")," FPS"),metric("5% low",stats?.optDouble("low5")?:Double.NaN," FPS"),metric("Power",telemetry?.optDouble("averageDischargeW")?:Double.NaN," W")).joinToString(" · ")
            val notification=Notification.Builder(context,CHANNEL).setSmallIcon(android.R.drawable.ic_menu_info_details)
                .setContentTitle("Recording completed").setContentText(info)
                .setStyle(Notification.BigTextStyle().bigText(info+if(detail.isEmpty())"" else "\n"+detail))
                .setContentIntent(pending).addAction(Notification.Action.Builder(null,"View session",pending).build())
                .setAutoCancel(true).setOnlyAlertOnce(true).build()
            manager.notify("session:"+id,241,notification)
        }catch(_:Exception){}
    }
}
