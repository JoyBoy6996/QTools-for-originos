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
        if(hardwareDemand!=next){
            hardwareDemand=next
            hardwareValues=retainHardware(next,hardwareValues)
        }
    }
    @Synchronized fun publishHardware(demand: HardwareDemand, values: HardwareValues) {
        if(hardwareDemand==demand&&reading?.token==demand.token&&values.token==demand.token)
            hardwareValues=mergeHardware(demand,hardwareValues,values)
    }

    // Hardware is device-wide, but never crosses a monitor token or a disabled group.
    // Preserve original timestamps; HudPolicy checks each field's age when drawing.
    internal fun retainHardware(demand:HardwareDemand?,previous:HardwareValues?):HardwareValues? {
        if(demand==null||previous==null||previous.token!=demand.token)return null
        return HardwareValues(previous.token,previous.groups.filterKeys{it in demand.groups})
    }

    internal fun mergeHardware(demand:HardwareDemand,previous:HardwareValues?,incoming:HardwareValues):HardwareValues? {
        val retained=retainHardware(demand,previous)
        if(incoming.token!=demand.token)return retained
        val groups=retained?.groups.orEmpty().toMutableMap()
        for((group,value) in incoming.groups){
            if(group !in demand.groups)continue
            val old=groups[group]
            // A partial or late batch cannot erase newer device readings; a new explicit
            // unavailable value still replaces the old group and is shown as unavailable.
            val at=value.optLong("sampledAt",-1)
            if(at>=0&&(old==null||at>=old.optLong("sampledAt",-1)))groups[group]=value
        }
        return HardwareValues(demand.token,groups.toMap())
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
