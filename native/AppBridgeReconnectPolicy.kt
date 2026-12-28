package com.qtools.originos

/** Pure retry/selection decisions, separated for host-side regression tests. */
internal object AppBridgeReconnectPolicy {
    private val columns=Regex("\\s+")
    private val ownerAppUid=Regex("u0_a([0-9]+)")
    fun delay(attempt:Int):Long=1000L shl attempt.coerceIn(0,3)
    fun eligible(selected:Boolean,invalidated:Boolean,closed:Boolean,inFlight:Boolean,attached:Boolean,
                 now:Long,next:Long,manual:Boolean=false,newProcess:Boolean=false):Boolean =
        selected&&!invalidated&&!closed&&!inFlight&&(manual||(!attached&&(newProcess||now>=next)))
    fun matches(uid:Int,line:String):Boolean {
        val fields=line.trim().split(columns,limit=3)
        if(fields.size!=3||fields[1].toIntOrNull()==null)return false
        val actualUid=fields[0].toIntOrNull()?:ownerAppUid.matchEntire(fields[0])?.groupValues?.get(1)?.toIntOrNull()?.takeIf{it in 0..89999}?.plus(10000)
        return actualUid==uid
    }
}
