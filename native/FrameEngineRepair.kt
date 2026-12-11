package com.qtools.originos

/** Reconcile inactive vendor resets without losing the original recovery journal. */
internal object FrameEngineRepair {
    enum class State { MATCHED, REAPPLIED, INTERRUPTED, CONFLICT, FAILED }
    data class Result(val state:State,val values:Map<FrameEnginePolicy.Key,String?>,val detail:String="")
    fun check(settings:FrameEngineTransaction.Settings,entries:List<FrameEngineTransaction.Entry>,
        eligible:()->Boolean):Result{
        val seen=linkedMapOf<FrameEnginePolicy.Key,String?>()
        try{
            for(e in entries)seen[e.key]=settings.read(e.key)
            fun foreign(e:FrameEngineTransaction.Entry,v:String?)=
                v!=e.requested&&!FrameEnginePolicy.inactive(e.key,v)
            fun detail(e:FrameEngineTransaction.Entry,v:String?)=
                e.key.setting+": expected "+e.requested+", read "+(v?:"absent")
            entries.firstOrNull{foreign(it,seen[it.key])}?.let{
                return Result(State.CONFLICT,seen,detail(it,seen[it.key]))
            }
            if(entries.all{seen[it.key]==it.requested})return Result(State.MATCHED,seen)
            for(e in entries){
                if(!eligible())return Result(State.INTERRUPTED,seen,"Target changed")
                val current=settings.read(e.key);seen[e.key]=current
                if(foreign(e,current))return Result(State.CONFLICT,seen,detail(e,current))
                if(current!=e.requested){
                    settings.write(e.key,e.requested)
                    val actual=settings.read(e.key);seen[e.key]=actual
                    if(actual!=e.requested)return Result(
                        if(foreign(e,actual))State.CONFLICT else State.FAILED,seen,detail(e,actual))
                }
            }
            if(!eligible())return Result(State.INTERRUPTED,seen,"Target changed")
            return Result(State.REAPPLIED,seen)
        }catch(e:Exception){return Result(State.FAILED,seen,e.message?:e.javaClass.simpleName)}
        catch(_:LinkageError){return Result(State.FAILED,seen,"Platform API unavailable")}
    }
}
