package com.qtools.originos

/** Manual sampling request. The owning backend serializes operations; no timer or automatic reapply. */
internal class TouchEngineRateSession(private val io:IO){
    interface IO{
        fun guard()
        fun status():String
        fun game():String
        fun capability():Int
        fun mode(value:Int)
    }
    var owns=false
        private set
    var last="No session requested"
        private set
    private fun release(){owns=false}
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
    fun start(){
        io.guard()
        check(!owns&&io.status()=="0"&&io.game().isEmpty()){"Close games and clear existing high-rate state before starting"}
        val capability=io.capability()
        check(TouchEnginePolicy.supported(capability)){"Unsupported high-rate capability"}
        check(io.status()=="0"&&io.game().isEmpty()){"OEM state changed before activation"}
        owns=true
        try{
            io.mode(capability)
            check(io.status()=="1"){"High-rate status not confirmed"}
            last="Mode "+capability+" requested; service status active"
        }catch(e:Exception){
            try{stop()}catch(_:Exception){last="Activation failed; reset incomplete"}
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
    // Provider shutdown is not a user OFF request. The app retains its recovery marker.
    fun close(){release()}
}
