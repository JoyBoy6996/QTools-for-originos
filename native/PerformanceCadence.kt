package com.qtools.originos

/** Fixed recording cadence, independent from adaptive frame sampling. */
internal object PerformanceCadence {
    const val OVERLAY_MS=1000L
    const val CHECKPOINT_MS=1000L
    const val LAYER_REFRESH_NS=8_000_000_000L
    const val FOREGROUND_MS=750L
    const val FOREGROUND_DUMP_MS=1500L
    const val FOREGROUND_FALLBACK_BUDGET_MS=300L
    // Retain the existing recovery bound; detailed FPS pages are incremental.
    const val HISTORY_MS=5000L
    const val NETWORK_MAX_GAP_MS=12000L
    const val DISK_MAX_GAP_MS=12000L
    const val POWER_MAX_GAP_MS=5000L
    val groups=linkedMapOf("processor" to 1000L,"battery" to 2000L,"memory" to 5000L,"storage" to 5000L,"network" to 5000L,"display" to 2000L)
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
        key in setOf("ramUsed","ramAvailable","swapUsed","rxKBps","txKBps","diskReadMiBs","diskWriteMiBs","memoryFrequency","rxBytes","txBytes","diskReadMiBs","diskWriteMiBs")->5000L
        else->1000L
    }
}
