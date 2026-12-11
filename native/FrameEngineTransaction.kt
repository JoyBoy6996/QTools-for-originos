package com.qtools.originos

/** The caller must serialize all operations across providers and supply a durable journal. */
internal object FrameEngineTransaction {
    data class Entry(val key:FrameEnginePolicy.Key,val before:String?,val requested:String)
    data class Snapshot(val entries:List<Entry>)
    interface Settings {
        /** Null means absent, not a failed read. Failures must throw. */
        fun read(key:FrameEnginePolicy.Key):String?
        fun write(key:FrameEnginePolicy.Key,value:String?)
    }
    interface Journal {
        fun load():Snapshot?
        fun save(snapshot:Snapshot)
        fun clear()
    }
    enum class Recovery { NONE, RESTORED, EXTERNAL_CHANGE, PENDING }
    data class Result(val requested:Boolean,val recovery:Recovery,val error:String?=null)
    /** Journal stays on disk if any read, restore or clear fails. External changes are not overwritten. */
    fun recover(settings:Settings,journal:Journal):Recovery {
        return try{
            val snapshot=journal.load()?:return Recovery.NONE
            var external=false
            var pending=false
            for(e in snapshot.entries.asReversed()){
                try{
                    val actual=settings.read(e.key)
                    when{
                        actual==e.before->Unit
                        actual!=e.requested->external=true
                        else->{
                            settings.write(e.key,e.before)
                            if(settings.read(e.key)!=e.before)pending=true
                        }
                    }
                }catch(_:Exception){pending=true}
                catch(_:LinkageError){pending=true}
            }
            if(pending)Recovery.PENDING
            else {
                journal.clear()
                if(external)Recovery.EXTERNAL_CHANGE else Recovery.RESTORED
            }
        }catch(_:Exception){Recovery.PENDING}
        catch(_:LinkageError){Recovery.PENDING}
    }
    /** Readback verifies stored requests only, never actual panel output. */
    fun apply(profile:FrameEnginePolicy.Profile,pid:Int,settings:Settings,journal:Journal,
        stillEligible:()->Boolean):Result {
        check(journal.load()==null){"Recover previous Frame Engine session first"}
        val requests=FrameEnginePolicy.request(profile,pid)
        check(stillEligible()){"Foreground process changed"}
        val entries=requests.map{(key,value)->
            val before=settings.read(key)
            check(FrameEnginePolicy.inactive(key,before)){"Existing vendor request: "+key.setting}
            Entry(key,before,value)
        }
        val snapshot=Snapshot(entries)
        journal.save(snapshot) // Must be durable before first mutation.
        check(journal.load()==snapshot){"Journal verification failed"}
        return try{
            for(e in entries){
                check(stillEligible()){"Foreground process changed"}
                check(settings.read(e.key)==e.before){"Vendor setting changed before write"}
                settings.write(e.key,e.requested)
                check(settings.read(e.key)==e.requested){"Request not retained: "+e.key.setting}
            }
            check(stillEligible()){"Foreground process changed"}
            check(entries.all{settings.read(it.key)==it.requested}){"Request changed during apply"}
            Result(true,Recovery.NONE)
        }catch(e:Exception){
            Result(false,recover(settings,journal),e.message?.take(300)?:e.javaClass.simpleName)
        }catch(e:LinkageError){
            Result(false,recover(settings,journal),"Platform API unavailable")
        }
    }
}
