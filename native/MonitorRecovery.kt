package com.qtools.originos

/** No new monitoring session may be created automatically after process death. */
internal object MonitorRecovery{
    private val idPattern=Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
    fun validId(id:String)=idPattern.matches(id)
    fun fresh(id:String,saved:Long,now:Long)=validId(id)&&saved>=0&&now>=saved&&now-saved<=15000L
}
