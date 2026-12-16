package com.qtools.originos

/** Isolated journal: never restore a row modified by an external writer. */
internal object TouchEngineTransaction {
    data class Record(val original:String?,val requested:String?,val previous:String?,val pending:Boolean)
    interface Store{
        fun load():Record?
        fun save(record:Record)
        fun clear()
    }
    interface Settings{
        fun read(key:TouchEnginePolicy.Key):String?
        fun write(key:TouchEnginePolicy.Key,expected:String?,desired:String?)
    }
    fun apply(settings:Settings,store:Store,key:TouchEnginePolicy.Key,expected:String?,desired:String?){
        TouchEnginePolicy.checkedChange(key,expected,desired)
        val old=store.load()
        check(old?.pending!=true){"Restore incomplete edit first"}
        check(settings.read(key)==expected){"Setting changed externally"}
        check(old==null||old.requested==expected){"Setting changed externally; original backup retained"}
        if(key==TouchEnginePolicy.Key.GAMES)TouchEnginePolicy.preserveOriginalGames(if(old==null)expected else old.original,desired)
        if(expected==desired)return
        val next=Record(if(old==null)expected else old.original,desired,expected,true)
        store.save(next)
        try{
            settings.write(key,expected,desired)
            check(settings.read(key)==desired){"Readback mismatch"}
            store.save(next.copy(pending=false))
        }catch(e:Exception){
            val restored=runCatching{
                val current=settings.read(key)
                if(current!=expected){
                    check(current==desired){"External change"}
                    settings.write(key,current,expected)
                }
                check(settings.read(key)==expected)
                if(old==null)store.clear()else store.save(old)
            }.isSuccess
            throw IllegalStateException(if(restored)"Touch edit failed; previous value restored" else "Touch edit failed; recovery required",e)
        }
    }
    fun restore(settings:Settings,store:Store,key:TouchEnginePolicy.Key){
        val record=store.load()?:return
        val current=settings.read(key)
        if(current!=record.original){
            check(current==record.requested||(record.pending&&current==record.previous)){"External change preserved; backup retained"}
            settings.write(key,current,record.original)
        }
        check(settings.read(key)==record.original){"Restore readback mismatch"}
        store.clear()
    }
}
