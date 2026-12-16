package com.qtools.originos

/** Firmware-specific fixed Binder contract for System Tweaks. */
internal object EnhancedTouchPolicy {
    const val FINGERPRINT="iQOO/I2405i/I2405:17/CP2A.260605.016_V000L1/261119180321:user/release-keys"
    const val SERVICE="bbk_touch_screen_service"
    const val DESCRIPTOR="vivo.app.touchscreen.ITouchScreen"
    const val CAPABILITY=16
    const val SET_MODE=17
    private val parcel=Regex("""Result:\s*Parcel\(\s*([0-9a-fA-F]{8})(?:\s+([0-9a-fA-F]{8}))?\s+'[^']*'\s*\)""")
    fun capability(raw:String):Int{
        val m=parcel.matchEntire(raw.trim())?:error("Unexpected capability reply")
        check(m.groupValues[1]=="00000000"&&m.groupValues[2].isNotEmpty()){"Touch capability rejected"}
        return m.groupValues[2].toLong(16).toInt()
    }
    fun checkSetter(raw:String){
        val m=parcel.matchEntire(raw.trim())?:error("Unexpected sampling reply")
        check(m.groupValues[1]=="00000000"&&m.groupValues[2].isEmpty()){"Sampling request rejected"}
    }
    fun supported(cap:Int)=cap in 1..2
}
