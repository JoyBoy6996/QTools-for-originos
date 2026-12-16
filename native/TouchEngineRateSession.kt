package com.qtools.originos

/** Pure session state machine. The owning backend serializes requests and expiry. */
internal class TouchEngineRateSession(
    private val io:IO,
    private val now:()->Long,
    private val schedule:(Long,()->Unit)->(()->Unit)
){
    interface IO{
        fun guard()
        fun status():String
        fun game():String
        fun capability():Int
        fun mode(value:Int)
    }
    private var cancel:(()->Unit)?=null
    var owns=false
        private set
    private var deadline=0L
    var last="No session requested"
        private set
    val remainingMs get()=if(owns)(deadline-now()).coerceAtLeast(0)else 0
    private fun release(){owns=false;deadline=0;cancel?.invoke();cancel=null}
    fun observe(status:String){
        if(owns&&status=="0"){release();last="High-rate status cleared by OEM or session ended"}
    }
    fun stop(){
        if(!owns)return
        io.guard()
        val status=io.status()
        if(status=="0"){release();last="Mode already cleared";return}
        check(status=="1"){"Unknown service status; recovery required"}
        check(io.game().isEmpty()){"A game is now reported; OEM policy preserved. Close the game before recovery"}
        io.mode(0)
        check(io.status()=="0"){"Reset readback mismatch; recovery required"}
        release()
        last="Mode 0 requested; service status cleared"
    }
    private fun expire(){
        if(owns){
            try{stop()}catch(e:Exception){deadline=0;last="Automatic reset incomplete: "+(e.message?:"unknown").take(180)}
        }
    }
    fun start(){
        io.guard()
        check(!owns&&io.status()=="0"&&io.game().isEmpty()){"Close games and clear existing high-rate state before starting"}
        val capability=io.capability()
        check(TouchEnginePolicy.supported(capability)){"Unsupported high-rate capability"}
        check(io.status()=="0"&&io.game().isEmpty()){"OEM state changed before activation"}
        owns=true;deadline=now()+TouchEnginePolicy.DURATION_MS
        try{
            cancel=schedule(TouchEnginePolicy.DURATION_MS){expire()}
            io.mode(capability)
            check(io.status()=="1"){"High-rate status not confirmed"}
            last="Mode "+capability+" requested; service status active"
        }catch(e:Exception){
            try{stop()}catch(_:Exception){deadline=0;last="Activation failed; reset incomplete"}
            throw e
        }
    }
    /** Only an explicit app recovery action may call this after owner loss. */
    fun recover(){
        io.guard()
        if(owns){stop();return}
        val status=io.status()
        if(status=="0"){last="Mode already cleared";return}
        check(status=="1"&&io.game().isEmpty()){"Close games and verify service state before recovery"}
        io.mode(0)
        check(io.status()=="0"){"Recovery readback mismatch"}
        last="Explicit recovery requested mode 0; service status cleared"
    }
    fun close(){try{stop()}finally{cancel?.invoke();cancel=null}}
}
