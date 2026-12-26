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
    data class HardwareDemand(val token:Long,val groups:Set<String>)
    data class HardwareValues(val token:Long,val groups:Map<String,JSONObject>)
    @Volatile var hardwareDemand:HardwareDemand?=null
        private set
    @Volatile var hardwareValues:HardwareValues?=null
        private set
    @Synchronized fun demand(token:Long,metrics:Set<String>) {
        if(reading?.token!=token)return
        val groups=HudPolicy.requiredGroups(metrics)
        val next=groups.takeIf{it.isNotEmpty()}?.let{HardwareDemand(token,it)}
        if(hardwareDemand!=next){hardwareDemand=next;hardwareValues=null}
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
