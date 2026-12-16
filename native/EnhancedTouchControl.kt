package com.qtools.originos

/** Manual-only high-rate request; no timer, retained service or boot reapply. */
internal object EnhancedTouchControl {
    interface IO {
        fun status():String
        fun game():String
        fun capability():Int
        fun mode(value:Int)
    }
    fun set(io:IO,enabled:Boolean){
        val capability=io.capability()
        check(EnhancedTouchPolicy.supported(capability)){"Unsupported high-rate capability"}
        val expected=if(enabled)"0" else "1"
        val desired=if(enabled)"1" else "0"
        val before=io.status()
        if(!enabled&&before==desired)return
        check(before==expected){"External or unknown high-rate state; refresh before retrying"}
        check(io.game().isEmpty()){"Close games before changing Enhanced Touch"}
        check(io.status()==expected){"High-rate state changed; refresh before retrying"}
        io.mode(if(enabled)capability else 0)
        check(io.status()==desired){"High-rate readback mismatch; recovery required"}
    }
}
