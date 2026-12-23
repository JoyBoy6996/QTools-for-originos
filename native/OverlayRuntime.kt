package com.qtools.originos

import android.os.SystemClock
import org.json.JSONObject

/** Shared in-app process state; no React rendering or second privileged sampling loop. */
internal object OverlayRuntime {
    data class Reading(val token: Long, val json: String, val receivedMs: Long, val stop: (Long) -> Unit, val record: (Long, Int) -> Unit) {
        val parsed:JSONObject by lazy { JSONObject(json) }
        val active:Boolean get()=parsed.optString("state") !in setOf("stopped","error","disconnected")
    }
    @Volatile var reading: Reading? = null
        private set
    data class HardwareDemand(val token: Long, val battery: Boolean, val usage: Boolean, val temperature: Boolean, val gpuUsage: Boolean, val gpuTemperature: Boolean, val power: Boolean)
    data class HardwareValues(val token: Long, val battery: OverlayPolicy.Metric?, val usage: OverlayPolicy.Metric?, val temperature: OverlayPolicy.Metric?, val gpuUsage: OverlayPolicy.Metric? = null, val gpuTemperature: OverlayPolicy.Metric? = null, val power: OverlayPolicy.Metric? = null)
    @Volatile var hardwareDemand: HardwareDemand? = null
        private set
    @Volatile var hardwareValues: HardwareValues? = null
        private set
    @Synchronized fun demand(token: Long, settings: OverlaySettings?) {
        if (reading?.token != token) return
        val next = settings?.takeIf { it.addOnCount > 0 }?.let {
            HardwareDemand(token, it.batteryTemperature, it.cpuUsage, it.cpuTemperature, it.gpuUsage, it.gpuTemperature, it.batteryPower)
        }
        if (hardwareDemand != next) {
            hardwareDemand = next
            hardwareValues = null
        }
    }
    @Synchronized fun publishHardware(demand: HardwareDemand, values: HardwareValues) {
        if (hardwareDemand == demand && reading?.token == demand.token) hardwareValues = values
    }

    private var sequence = 0L
    @Volatile private var observer:(()->Unit)?=null
    @Synchronized fun subscribe(callback:()->Unit){observer=callback}
    @Synchronized fun unsubscribe(callback:()->Unit){if(observer===callback)observer=null}
    private fun changed(){try{observer?.invoke()}catch(_:Exception){/* UI cannot invalidate a monitor checkpoint. */}}

    @Synchronized fun begin(json: String, stop: (Long) -> Unit, record: (Long, Int) -> Unit): Long {
        val token = maxOf(++sequence, SystemClock.elapsedRealtimeNanos())
        sequence = token
        hardwareDemand = null; hardwareValues = null
        reading = Reading(token, json, SystemClock.elapsedRealtime(), stop, record)
        changed()
        return token
    }

    @Synchronized fun publish(token: Long, json: String) {
        val old = reading ?: return
        if (old.token == token){reading = old.copy(json = json, receivedMs = SystemClock.elapsedRealtime());changed()}
    }

    @Synchronized fun clear(token: Long) {
        if (reading?.token == token){hardwareDemand = null; hardwareValues = null; reading = null;changed()}
    }

    fun requestStop(token: Long) {
        val old = reading
        if (old?.token == token) old.stop(token)
    }

    fun requestRecording(token: Long, minutes: Int) {
        val old = reading
        if (old?.token == token) old.record(token, minutes)
    }

    fun active(raw: String): Boolean = JSONObject(raw).optString("state") !in setOf("stopped", "error", "disconnected")
}
