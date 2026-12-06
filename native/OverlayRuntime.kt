package com.qstats.originos

import android.os.SystemClock
import org.json.JSONObject

/** Shared in-app process state; no React rendering or second privileged sampling loop. */
internal object OverlayRuntime {
    data class Reading(val token: Long, val json: String, val receivedMs: Long, val stop: (Long) -> Unit)
    @Volatile var reading: Reading? = null
        private set
    private var sequence = 0L

    @Synchronized fun begin(json: String, stop: (Long) -> Unit): Long {
        val token = maxOf(++sequence, SystemClock.elapsedRealtimeNanos())
        sequence = token
        reading = Reading(token, json, SystemClock.elapsedRealtime(), stop)
        return token
    }

    @Synchronized fun publish(token: Long, json: String) {
        val old = reading ?: return
        if (old.token == token) reading = old.copy(json = json, receivedMs = SystemClock.elapsedRealtime())
    }

    @Synchronized fun clear(token: Long) {
        if (reading?.token == token) reading = null
    }

    fun requestStop(token: Long) {
        val old = reading
        if (old?.token == token) old.stop(token)
    }

    fun active(raw: String): Boolean = JSONObject(raw).optString("state") !in setOf("stopped", "error", "disconnected")
}
