package com.qtools.originos

import java.util.concurrent.Future
import java.util.concurrent.TimeUnit

/** Drain an already-started request within its original deadline even if the
 * session is cancelled. Never start a second Binder operation on a busy lane.
 */
internal class PerformanceDeadlineWait(private val deadlineNs:Long){
    var interrupted=false
        private set
    fun <T> await(future:Future<T>):T{
        while(true){
            if(Thread.interrupted())interrupted=true
            try{return future.get((deadlineNs-System.nanoTime()).coerceAtLeast(1),TimeUnit.NANOSECONDS)}
            catch(_:InterruptedException){interrupted=true}
        }
    }
    fun restoreInterrupt(){if(interrupted)Thread.currentThread().interrupt()}
}
