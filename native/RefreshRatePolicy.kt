package com.qtools.originos

import kotlin.math.abs

/** Transaction policy. A true Binder return means queued, never confirmed applied. */
internal object RefreshRatePolicy {
    val requests=listOf(60,90,120,144)
    fun supported(modes:List<Double>)=requests.filter{rate->modes.any{it.isFinite()&&abs(it-rate)<0.6}}
    data class State(val handleA:Long,val handleB:Long,val selected:Int=0,val index:Int=0,
        val boot:Boolean=false,val pending:String="",val message:String="No saved request")
    interface Store { fun save(state:State) }
    interface Votes { fun acquire(handle:Long,rate:Int):Boolean; fun release(handle:Long):Boolean }
    private fun handle(s:State,index:Int)=if(index==0)s.handleA else s.handleB
    fun apply(s:State,rate:Int,allowed:List<Int>,store:Store,votes:Votes):State {
        require(rate in requests&&rate in allowed){"Rate is not supported by the detected display"}
        check(s.pending.isEmpty()){"Reset QTools votes before submitting another request"}
        val index=1-s.index
        val staged=s.copy(pending="apply",message="Request in progress; reset if interrupted")
        store.save(staged)
        if(!votes.acquire(handle(s,index),rate)){
            val result=staged.copy(message="Acquire not confirmed; reset QTools votes before retrying")
            store.save(result);return result
        }
        val next=s.copy(selected=rate,index=index,pending="cleanup",message="Request submitted; releasing old vote")
        store.save(next)
        val released=votes.release(handle(s,s.index))
        val result=next.copy(pending=if(released)"" else "cleanup",
            message=if(released)"${rate} Hz request submitted" else "Request submitted, but old vote release not confirmed. Reset required.")
        store.save(result);return result
    }
    fun reset(s:State,store:Store,votes:Votes):State {
        val staged=s.copy(pending="reset",message="Reset in progress; boot restore blocked")
        store.save(staged)
        val first=votes.release(s.handleA)
        val second=votes.release(s.handleB)
        val ok=first&&second
        val result=if(ok)s.copy(selected=0,pending="",message="QTools vote releases submitted; system policy is in control of its own votes")
            else staged.copy(message="Vote release not confirmed; retry reset")
        store.save(result);return result
    }
    fun bootEligible(s:State)=s.boot&&s.pending.isEmpty()&&s.selected in requests
}
