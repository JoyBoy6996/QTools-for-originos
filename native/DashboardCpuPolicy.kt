package com.qtools.originos
import org.json.JSONObject
internal object DashboardCpuPolicy {
    fun valid(sample:JSONObject?,now:Long):Double? {
        if(sample==null)return null
        val at=sample.optJSONObject("fieldSampledAt")?.optLong("cpuUsage",sample.optLong("sampledAt",-1L))
            ?:sample.optLong("sampledAt",-1L)
        if(at<0||now-at !in 0L..3000L)return null
        return sample.optJSONObject("values")?.optDouble("cpuUsage",Double.NaN)?.takeIf{it.isFinite()&&it in 0.0..100.0}
    }
}
