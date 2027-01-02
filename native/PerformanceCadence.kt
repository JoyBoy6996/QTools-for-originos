package com.qtools.originos

/** Fixed recording cadence, independent from adaptive frame sampling. */
internal object PerformanceCadence {
    const val OVERLAY_MS=1000L
    const val CHECKPOINT_MS=1000L
    const val LAYER_REFRESH_NS=8_000_000_000L
    const val FOREGROUND_MS=750L
    const val SYSTEM_FOREGROUND_MS=500L
    const val FOREGROUND_DUMP_MS=1500L
    const val FOREGROUND_FALLBACK_BUDGET_MS=300L
    // Retain the existing recovery bound; detailed FPS pages are incremental.
    const val HISTORY_MS=5000L
    const val MEMORY_MS=2000L
    const val NETWORK_MS=2000L
    const val FAST_GROUP_FRESHNESS_MS=5000L
    const val NETWORK_MAX_GAP_MS=5000L
    const val DISK_MAX_GAP_MS=12000L
    const val POWER_MAX_GAP_MS=5000L
    val groups=linkedMapOf("processor" to 1000L,"battery" to 2000L,"memory" to MEMORY_MS,"storage" to 5000L,"network" to NETWORK_MS,"display" to 2000L)
    // Offset expensive discovery at session start without delaying FPS sampling.
    fun initialOffset(group:String):Long=when(group){
        "processor","battery"->0L
        "memory","network","display"->500L
        "storage"->750L
        else->0L
    }
    fun period(key:String):Long=when{
        key=="thermalHeadroom"->10000L
        key.endsWith("Temperature")||key=="batteryC"||key=="thermalStatus"||key.startsWith("battery")||key=="dashboardDisplayHz"->2000L
        key in setOf("ramUsed","ramAvailable","swapUsed","zramMemory","memoryFrequency")->MEMORY_MS
        key in setOf("rxKBps","txKBps","rxBytes","txBytes")->NETWORK_MS
        key in setOf("diskReadMiBs","diskWriteMiBs")->5000L
        else->1000L
    }
}

// Cumulative byte counters are paired against their actual acquisition times, not the nominal cadence.
internal object NetworkRatePolicy {
    fun rates(old:Triple<Long,Long,Long>?,current:Triple<Long,Long,Long>,maxGapMs:Long):Pair<Double,Double>? {
        if(old==null||old.first<0||old.second<0||current.first<old.first||current.second<old.second)return null
        val dt=current.third-old.third
        if(dt !in 1L..maxGapMs)return null
        return (current.first-old.first).toDouble()/dt to (current.second-old.second).toDouble()/dt
    }
}
