package com.qtools.originos

/** A disable-only allowlist. No arbitrary settings names, values, or commands. */
internal object DebuggingDisablePolicy {
    const val OP="debugging.disable"
    fun keys(target:String):List<String> = when(target){
        "developer"->listOf("development_settings_enabled")
        "wireless"->listOf("adb_wifi_enabled")
        // Disable wireless before Developer Options, which may itself shut down adbd.
        "both"->listOf("adb_wifi_enabled","development_settings_enabled")
        else->throw IllegalArgumentException("Unknown debugging option")
    }
    fun complete(target:String,developer:Boolean,wireless:Boolean):Boolean=when(target){
        "developer"->!developer
        "wireless"->!wireless
        "both"->!developer&&!wireless
        else->throw IllegalArgumentException("Unknown debugging option")
    }
}
