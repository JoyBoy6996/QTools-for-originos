package com.qtools.originos

import java.util.concurrent.atomic.AtomicBoolean

/** Bounded retry delay; a failed provider must never poison the session. */
internal class FrameEngineRetry(private val clock:()->Long,private val delayMs:Long=5000L){
    private var retryAt=0L
    fun ready()=clock()>=retryAt
    fun failed(){retryAt=clock()+delayMs}
    fun connected(){retryAt=0L}
}

/** The old UID is metadata from a shell-private journal, not caller authority.
 * On reinstall, verify the new owner rather than trusting an arbitrary UID.
 */
internal object FrameEngineJournalOwner{
    fun accepts(recorded:Int,current:Int,installedOwner:()->Int):Boolean =
        recorded in 10000..99999&&current in 10000..99999&&
            (recorded==current||installedOwner()==current)
}

/** Coalesces events, but records another pass even if one is already running. */
internal class FrameEngineWakeups {
    private val dirty=AtomicBoolean(false)
    private val queued=AtomicBoolean(false)
    fun signal(){dirty.set(true)}
    fun acquire()=queued.compareAndSet(false,true)
    fun consume()=dirty.getAndSet(false)
    fun release(){queued.set(false)}
    fun pending()=dirty.get()
}
