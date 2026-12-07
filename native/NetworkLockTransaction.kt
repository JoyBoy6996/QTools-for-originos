package com.qtools.originos

/** Small, platform-independent transaction policy; the adapter owns the durable journal. */
internal data class AssistantSnapshot(val previous:String?,val temporary:String)
internal enum class AssistantCleanup { RESTORED, CHANGED_EXTERNALLY, FAILED }
internal interface AssistantStore {
    fun current():String?
    fun write(value:String?):Boolean
    fun pending():Boolean
    fun snapshot():AssistantSnapshot
    fun save(value:AssistantSnapshot)
    fun clear()
}
internal object NetworkLockTransaction {
    fun recover(store:AssistantStore):AssistantCleanup {
        return try {
            val snapshot=store.snapshot()
            val current=store.current()
            val result=when {
                current==snapshot.previous -> AssistantCleanup.RESTORED
                current!=snapshot.temporary -> AssistantCleanup.CHANGED_EXTERNALLY
                store.write(snapshot.previous)&&store.current()==snapshot.previous -> AssistantCleanup.RESTORED
                else -> AssistantCleanup.FAILED
            }
            if(result!=AssistantCleanup.FAILED)store.clear()
            result
        }catch(_:Exception){AssistantCleanup.FAILED}
    }
    data class Outcome(val requested:Boolean,val trigger:String?,val error:String?,val cleanup:AssistantCleanup?)
    fun launch(store:AssistantStore,target:String,trigger:()->String):Outcome {
        check(!store.pending()){"Assistant recovery required before another launch"}
        val snapshot=AssistantSnapshot(store.current(),target)
        store.save(snapshot)
        var method:String?=null
        var error:String?=null
        var cleanup:AssistantCleanup?=null
        try {
            // Do not overwrite a choice changed while the journal was being written.
            check(store.current()==snapshot.previous){"Assistant changed before launch"}
            check(store.write(target)&&store.current()==target){"Temporary assistant setting rejected"}
            method=trigger()
        }catch(e:Exception){error=e.javaClass.simpleName+(e.message?.let{": "+it.take(250)}?:"")}
        catch(e:LinkageError){error="Platform API unavailable: "+e.javaClass.simpleName}
        finally {cleanup=recover(store)}
        return Outcome(method!=null,method,error,cleanup)
    }
}
