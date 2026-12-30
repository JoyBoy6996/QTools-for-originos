package com.qtools.originos

/** Admission uses the control lock, but the work itself does not. All callers
 * must use the same control lock when checking incompatible operations.
 */
internal class DaemonExclusiveWork(private val lock:Any){
    private var active=false
    fun busy()=synchronized(lock){active}
    fun <T> run(validate:()->Unit, action:()->T):T{
        synchronized(lock){
            validate()
            check(!active){"Another tool operation is in progress"}
            active=true
        }
        try{return action()}finally{synchronized(lock){active=false}}
    }
}
