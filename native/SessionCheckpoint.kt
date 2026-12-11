package com.qtools.originos

import org.json.JSONObject

/** Latest successful service response, retained independently of the Binder process.
 * Writes belong to the checkpoint worker. Published JSON is immutable by convention:
 * readers must never modify it; create a new JSONObject(current()) for any mutation.
 */
internal class SessionCheckpoint {
    private data class Value(val raw:String,val json:JSONObject,val state:String)
    @Volatile private var value=Value("{\"state\":\"stopped\"}",JSONObject().put("state","stopped"),"stopped")
    fun current():String=value.raw
    fun readOnlyJson():JSONObject=value.json

    fun record(raw:String):String {
        val next=JSONObject(raw)
        val state=next.getString("state")
        require(state in setOf("waiting_game","paused","searching","warming","monitoring","idle","unavailable","stopped","error"))
        value=Value(raw,next,state)
        return raw
    }

    fun isActive():Boolean=value.state !in setOf("stopped","error","disconnected")

    fun disconnect():String {
        if(isActive()){
            val next=JSONObject(value.raw)
            next.optJSONObject("recording")?.let{recording->
                if(recording.optBoolean("active"))recording.put("active",false).put("historyStatus","interrupted")
            }
            next.put("state","disconnected").put("fps",JSONObject.NULL)
                .put("error","Shizuku disconnected. Showing the last saved session snapshot.")
            value=Value(next.toString(),next,"disconnected")
        }
        return value.raw
    }
}
