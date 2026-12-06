package com.qstats.originos

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.TrafficStats
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.os.StatFs
import android.os.SystemClock
import android.hardware.display.DisplayManager
import android.view.Display
import org.json.JSONObject
import java.io.File

internal class DeviceMetrics(private val context: Context) {
    private var lastCpu: Pair<Long,Long>? = null
    private var lastNetwork: Triple<Long,Long,Long>? = null
    private fun read(path: String): String? = try { File(path).bufferedReader().use { it.readLine() } } catch (_: Exception) { null }
    private fun cpuUsage(): Double? {
        val fields = read("/proc/stat")?.trim()?.split(Regex("\\s+")) ?: return null
        if (fields.firstOrNull() != "cpu") return null
        val values = fields.drop(1).take(8).mapNotNull { it.toLongOrNull() }
        if (values.size < 4) return null
        val idle = values[3] + (values.getOrNull(4) ?: 0L)
        val total = values.sum()
        val old = lastCpu
        lastCpu = total to idle
        if (old == null || total <= old.first || idle < old.second) return null
        return (100.0 * (1.0 - (idle-old.second).toDouble()/(total-old.first))).coerceIn(0.0,100.0)
    }

    fun snapshot(): JSONObject {
        val j = JSONObject()
        fun put(key: String, value: Any?) { j.put(key,value ?: JSONObject.NULL) }
        val battery = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val manager = context.getSystemService(BatteryManager::class.java)
        val temp = battery?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
        val current = manager?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
        val level = manager?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        val power = context.getSystemService(PowerManager::class.java)
        val display = context.getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY)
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
        put("thermalStatus",if(Build.VERSION.SDK_INT>=29) power?.currentThermalStatus else null)
        put("dashboardDisplayHz",display?.refreshRate?.toDouble())
        put("resolution",display?.mode?.let { "${it.physicalWidth} × ${it.physicalHeight}" })
        put("cpuUsage",cpuUsage())
        put("cpuCores",Runtime.getRuntime().availableProcessors())
        val frequencies = (0 until Runtime.getRuntime().availableProcessors().coerceAtMost(32)).mapNotNull {
            read("/sys/devices/system/cpu/cpu$it/cpufreq/scaling_cur_freq")?.trim()?.toLongOrNull()?.takeIf { v -> v > 0 }
        }
        put("cpuFrequency",frequencies.maxOrNull()?.let { it/1000.0 })
        put("gpuUsage",null)
        put("gpuFrequency",read("/sys/class/kgsl/kgsl-3d0/gpuclk")?.trim()?.toLongOrNull()?.takeIf { it>0 }?.let { it/1e6 })
        put("cpuTemperature",null)
        put("gpuTemperature",null)
        val memory = ActivityManager.MemoryInfo()
        context.getSystemService(ActivityManager::class.java)?.getMemoryInfo(memory)
        put("ramTotal",memory.totalMem.takeIf { it>0 }?.let { it/1073741824.0 })
        put("ramUsed",memory.totalMem.takeIf { it>0 }?.let { (it-memory.availMem).coerceAtLeast(0)/1073741824.0 })
        val storage = StatFs(context.filesDir.absolutePath)
        put("storageTotal",storage.totalBytes/1073741824.0)
        put("storageUsed",(storage.totalBytes-storage.availableBytes)/1073741824.0)
        put("uptimeSeconds",SystemClock.elapsedRealtime()/1000)
        put("device",Build.MANUFACTURER + " " + Build.MODEL)
        put("os","Android " + Build.VERSION.RELEASE)
        put("soc",if(Build.VERSION.SDK_INT>=31) Build.SOC_MANUFACTURER+" "+Build.SOC_MODEL else Build.HARDWARE)
        val conn = context.getSystemService(ConnectivityManager::class.java)
        val caps = conn?.getNetworkCapabilities(conn.activeNetwork)
        put("connection",when {
            caps == null -> "None / unavailable"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Mobile data"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
            else -> "Other"
        })
        val rx = TrafficStats.getTotalRxBytes(); val tx = TrafficStats.getTotalTxBytes(); val now = SystemClock.elapsedRealtime()
        val old = lastNetwork
        lastNetwork = if(rx>=0 && tx>=0) Triple(rx,tx,now) else null
        if(old!=null && now>old.third && rx>=old.first && tx>=old.second) {
            put("rxKBps",(rx-old.first).toDouble()/(now-old.third))
            put("txKBps",(tx-old.second).toDouble()/(now-old.third))
        } else { put("rxKBps",null); put("txKBps",null) }
        return j
    }
}
