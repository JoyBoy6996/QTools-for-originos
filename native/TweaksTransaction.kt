package com.qtools.originos

/** The app holds the cross-provider privilege gate while invoking this engine. */
internal object TweaksTransaction {
    data class Entry(val key:TweaksPolicy.Key,val original:String?,val requested:String?,val previous:String?)
    data class Record(val entries:List<Entry>,val pending:Boolean)
    interface Settings {
        fun read(key:TweaksPolicy.Key):String?
        fun writeChecked(key:TweaksPolicy.Key,expected:String?,desired:String?)
    }
    interface Journal {
        fun load():Record?
        fun save(record:Record)
        fun clear()
    }
    fun recoverable(entry:Entry,actual:String?,pending:Boolean)=actual==entry.original||actual==entry.requested||(pending&&actual==entry.previous)
    /** Pending records are saved before writing. Recovery never overwrites unexpected values. */
    fun restore(settings:Settings,journal:Journal):Boolean {
        val record=journal.load()?:return true
        var complete=true
        for(entry in record.entries.asReversed()){
            try{
                val actual=settings.read(entry.key)
                when{
                    actual==entry.original->Unit
                    actual==entry.requested||(record.pending&&actual==entry.previous)->{
                        settings.writeChecked(entry.key,actual,entry.original)
                        if(settings.read(entry.key)!=entry.original)complete=false
                    }
                    else->complete=false
                }
            }catch(_:Exception){complete=false}
        }
        if(complete)journal.clear()
        return complete
    }
    fun apply(settings:Settings,journal:Journal,desired:Map<TweaksPolicy.Key,String?>,expected:Map<TweaksPolicy.Key,String?>?=null){
        require(desired.isNotEmpty())
        val old=journal.load()
        check(old?.pending!=true){"Restore the previous incomplete operation first"}
        val before=desired.keys.associateWith{settings.read(it)}
        check(expected==null||expected.all{(key,value)->before.containsKey(key)&&before[key]==value}){"Setting changed before apply"}
        check(before.all{(key,value)->TweaksPolicy.baseline(key,value)}){"Missing or incompatible setting"}
        check(desired.all{(key,value)->TweaksPolicy.baseline(key,value)}){"Invalid requested value"}
        val prior=old?.entries.orEmpty().associateBy{it.key}
        check(prior.keys.all{it in desired}){"Incomplete feature update"}
        check(prior.values.all{before[it.key]==it.requested}){"Settings changed externally; review before restoring"}
        val entries=desired.mapNotNull{(key,value)->
            val actual=before[key]
            val previous=prior[key]
            if(previous==null&&actual==value)null
            else Entry(key,if(previous!=null)previous.original else actual,value,actual)
        }
        if(entries.isEmpty())return
        journal.save(Record(entries,true))
        try{
            for(entry in entries){
                if(entry.previous!=entry.requested)settings.writeChecked(entry.key,entry.previous,entry.requested)
                check(settings.read(entry.key)==entry.requested){"Setting readback mismatch: "+entry.key.row}
            }
            check(entries.all{settings.read(it.key)==it.requested}){"Settings changed during apply"}
            journal.save(Record(entries,false))
        }catch(e:Exception){
            // Undo only this failed edit. Do not deactivate an earlier successful
            // profile or discard its original backup.
            val restored=runCatching{
                var complete=true
                for(entry in entries.asReversed()){
                    try{
                        val actual=settings.read(entry.key)
                        when{
                            actual==entry.previous->Unit
                            actual==entry.requested->{
                                settings.writeChecked(entry.key,actual,entry.previous)
                                if(settings.read(entry.key)!=entry.previous)complete=false
                            }
                            else->complete=false
                        }
                    }catch(_:Exception){complete=false}
                }
                if(complete){
                    if(old==null)journal.clear() else journal.save(old)
                }
                complete
            }.getOrDefault(false)
            val summary=if(restored)"Apply failed; previous settings restored" else "Apply failed; recovery required"
            throw IllegalStateException(summary+" · "+(e.message?:e.javaClass.simpleName).take(500),e)
        }
    }
}
