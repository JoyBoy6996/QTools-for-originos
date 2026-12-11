package com.qtools.originos

import java.util.concurrent.atomic.AtomicBoolean

/** Reject concurrent hardware reads instead of queuing behind a busy collector. */
internal class PerformanceSingleFlight {
    private val busy=AtomicBoolean(false)
    fun <T> run(action:()->T):T {
        check(busy.compareAndSet(false,true)){"Hardware collector busy"}
        try{return action()}finally{busy.set(false)}
    }
}
