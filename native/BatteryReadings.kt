package com.qtools.originos

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.PowerManager
import android.os.SystemClock
import org.json.JSONObject

/** Shared public battery API readings. FPS callers always request a fresh sample. */
internal object BatteryReadings {
    private var at=-1L
    private var last:JSONObject?=null
    @Synchronized fun read(context:Context,maxAge:Long=0):JSONObject {
        val now=SystemClock.elapsedRealtime()
        val cached=last
        if(maxAge>0&&cached!=null&&now>=at&&now-at<=maxAge)return JSONObject(cached.toString())
        val j=JSONObject()
        fun put(key:String,value:Any?){j.put(key,value?:JSONObject.NULL)}
        val battery = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val manager = context.getSystemService(BatteryManager::class.java)
        val temp = battery?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
        val current = manager?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
        val level = manager?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        put("batteryC",temp?.takeIf { it != Int.MIN_VALUE }?.let { it/10.0 })
        put("batteryMa",current?.takeIf { it != Int.MIN_VALUE }?.let { it/1000.0 })
        put("batteryPercent",level?.takeIf { it in 0..100 })
        put("batteryVoltage",battery?.getIntExtra(BatteryManager.EXTRA_VOLTAGE,-1)?.takeIf { it>0 }?.let { it/1000.0 })
        put("batteryHealth",when(battery?.getIntExtra(BatteryManager.EXTRA_HEALTH,0)) {
            BatteryManager.BATTERY_HEALTH_GOOD -> "Good"
            BatteryManager.BATTERY_HEALTH_OVERHEAT -> "Overheat"
            BatteryManager.BATTERY_HEALTH_DEAD -> "Dead"
            BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "Over voltage"
            BatteryManager.BATTERY_HEALTH_COLD -> "Cold"
            BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE -> "Failure"
            else -> null
        })
        put("charging",manager?.isCharging)
        // Public broadcast extra is absent on unsupported versions/devices.
        put("batteryCycles",battery?.getIntExtra("android.os.extra.CYCLE_COUNT",-1)?.takeIf { it>=0 })
        put("batteryChargeMah",manager?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER)?.takeIf { it>=0 }?.div(1000.0))
        put("batteryCurrentAverageMa",manager?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_AVERAGE)?.takeIf { it!=Int.MIN_VALUE }?.div(1000.0))
        put("batteryTechnology",battery?.getStringExtra(BatteryManager.EXTRA_TECHNOLOGY)?.takeIf { it.isNotBlank() })
        put("batteryStatus",when(battery?.getIntExtra(BatteryManager.EXTRA_STATUS,0)) {
            BatteryManager.BATTERY_STATUS_CHARGING -> "Charging"
            BatteryManager.BATTERY_STATUS_DISCHARGING -> "Discharging"
            BatteryManager.BATTERY_STATUS_FULL -> "Full"
            BatteryManager.BATTERY_STATUS_NOT_CHARGING -> "Not charging"
            else -> null
        })
        val v=j.optDouble("batteryVoltage",Double.NaN);val ma=j.optDouble("batteryMa",Double.NaN)
        put("batteryPowerW",(v*ma/1000.0).takeIf { it.isFinite() })

        put("plugged",battery?.getIntExtra(BatteryManager.EXTRA_PLUGGED,-1)?.takeIf{it>=0})
        put("interactive",context.getSystemService(PowerManager::class.java)?.isInteractive)
        put("sampledAt",SystemClock.elapsedRealtime())
        put("uptime",SystemClock.uptimeMillis())
        put("wall",System.currentTimeMillis())
        at=j.getLong("sampledAt");last=JSONObject(j.toString())
        return j
    }
}
