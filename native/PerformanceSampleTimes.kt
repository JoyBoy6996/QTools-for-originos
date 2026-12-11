package com.qtools.originos

import org.json.JSONObject

/** A merged snapshot may contain cached readings from different clocks/times.
 * All times are Android elapsed realtime milliseconds, not wall clock.
 */
internal object PerformanceSampleTimes {
    fun presentKeys(values:JSONObject):Set<String>{
        val result=linkedSetOf<String>()
        for(key in values.keys())if(values.opt(key) is Number)result.add(key)
        val cores=values.optJSONArray("cores")
        if(cores!=null)for(i in 0 until cores.length()){
            val core=cores.optJSONObject(i)?:continue
            val id=core.optInt("id",-1)
            if(id !in 0..255||core.opt("online")==false)continue
            for((field,suffix) in listOf("mhz" to "MHz","usage" to "Usage","scalingMaxMHz" to "Limit"))
                if(core.opt(field) is Number)result.add("core"+id+suffix)
        }
        return result
    }
    fun fillMissing(times:JSONObject,values:JSONObject,at:Long){
        for(key in presentKeys(values))if(!times.has(key))times.put(key,at)
    }
    fun mergeNew(times:JSONObject,before:Set<String>,values:JSONObject,source:JSONObject,at:Long):Boolean {
        val incoming=source.optJSONObject("fieldSampledAt")
        var useful=false
        for(key in presentKeys(values))if(key !in before){
            times.put(key,incoming?.optLong(key,at)?:at)
            useful=true
        }
        return useful
    }
}
