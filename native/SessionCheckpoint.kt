package com.qstats.originos

import org.json.JSONObject

/** Latest successful service response, retained independently of the Binder process.
 * All calls are serialized on QStatsModule's worker. */
internal class SessionCheckpoint {
    private var raw = JSONObject().put("state", "stopped").toString()

    fun current(): String = raw

    fun record(value: String): String {
        val next = JSONObject(value)
        require(next.getString("state") in setOf("waiting_game", "paused", "searching", "warming", "monitoring", "idle", "unavailable", "stopped", "error"))
        raw = next.toString()
        return raw
    }

    fun isActive(): Boolean = JSONObject(raw).getString("state") !in setOf("stopped", "error", "disconnected")

    fun disconnect(): String {
        if (isActive()) {
            raw = JSONObject(raw)
                .put("state", "disconnected")
                .put("fps", JSONObject.NULL)
                .put("error", "Shizuku disconnected. Showing the last saved session snapshot.")
                .toString()
        }
        return raw
    }
}
