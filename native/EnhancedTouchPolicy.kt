package com.qtools.originos

/** Known hardware Binder contract; the live service and capability must also match. */
internal object EnhancedTouchPolicy {
    fun knownHardware(model:String,soc:String,platform:String)=model=="I2405"&&soc.equals("SM8735",true)&&platform.equals("sun",true)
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
