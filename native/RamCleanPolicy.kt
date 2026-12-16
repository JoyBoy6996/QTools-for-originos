package com.qtools.originos

/** Fail closed on incomplete or ambiguous OOM data. Never authorize a PID signal. */
internal object RamCleanPolicy {
    data class Oom(val pid:Int,val name:String,val uid:Int?,val cached:Boolean,val empty:Boolean,val aboveClient:Boolean,val cur:Int?,val set:Int?,val raw:Int?,val setRaw:Int?)
    private val count=Regex("^\\s*Process OOM control \\((\\d+) total,.*\\):\\s*$")
    private val header=Regex("^\\s*(?:Proc|PERS)\\s+#\\s*\\d+:.*?\\s(\\d+):([^/\\s]+)/([^\\s]+)(?:\\s+.*)?$")
    private val adjustment=Regex("^\\s*oom:\\s+max=-?\\d+ curRaw=(-?\\d+) setRaw=(-?\\d+) cur=(-?\\d+) set=(-?\\d+)\\s*$")
    private val cached=Regex("^\\s*cached=(true|false) empty=(true|false) hasAboveClient=(true|false)(?:\\s+.*)?$")
    private fun uid(raw:String):Int?{
        raw.toIntOrNull()?.let{return it.takeIf{n->n>=0}}
        val m=Regex("^u0a(\\d+)$").matchEntire(raw)?:return null
        return m.groupValues[1].toIntOrNull()?.takeIf{it in 0..9999}?.plus(10000)
    }
    fun oom(raw:String):List<Oom>{
        require(raw.length<=1_000_000)
        val lines=raw.lines()
        val counts=lines.mapNotNull{count.matchEntire(it)?.groupValues?.get(1)?.toIntOrNull()}
        val expected=counts.singleOrNull()?.takeIf{it in 1..4096}?:error("Unrecognized OOM inventory")
        val out=mutableListOf<Oom>()
        var active:Oom?=null
        var seenAdj=false
        var seenCached=false
        fun finish(){active?.let{out.add(it)};active=null;seenAdj=false;seenCached=false}
        for(line in lines){
            val t=line.trimStart()
            if(t.startsWith("Proc #")||t.startsWith("PERS #")){
                finish()
                val m=header.matchEntire(line)?:error("Incomplete OOM process identity")
                val pid=m.groupValues[1].toIntOrNull()?.takeIf{it>0}?:error("Invalid OOM PID")
                active=Oom(pid,m.groupValues[2],uid(m.groupValues[3]),false,false,true,null,null,null,null)
            }else if(active!=null){
                adjustment.matchEntire(line)?.let{m->
                    check(!seenAdj){"Duplicate OOM adjustment"};seenAdj=true
                    active=active!!.copy(raw=m.groupValues[1].toIntOrNull(),setRaw=m.groupValues[2].toIntOrNull(),
                        cur=m.groupValues[3].toIntOrNull(),set=m.groupValues[4].toIntOrNull())
                }
                cached.matchEntire(line)?.let{m->
                    check(!seenCached){"Duplicate cached state"};seenCached=true
                    active=active!!.copy(cached=m.groupValues[1]=="true",empty=m.groupValues[2]=="true",aboveClient=m.groupValues[3]=="true")
                }
            }
        }
        finish()
        check(out.size==expected&&out.map{it.pid}.distinct().size==out.size){"OOM inventory incomplete or changed"}
        return out
    }
    private val service=Regex("ServiceRecord\\{\\S+\\s+u(\\d+)\\s+([^/\\s]+)/[^}\\s]+")
    fun services(raw:String):Set<String>{
        check(raw.contains("ACTIVITY MANAGER SERVICES")&&!raw.contains("Permission Denial",true)&&!raw.contains("DUMP TIMEOUT",true)){"Service inventory unavailable"}
        val result=mutableSetOf<String>()
        for(line in raw.lineSequence()){
            val matches=service.findAll(line).toList()
            if(line.trimStart().startsWith("* ServiceRecord{")&&matches.isEmpty())error("Unknown service record")
            for(m in matches)if(m.groupValues[1]=="0")result.add(m.groupValues[2])
        }
        return result
    }
    fun eligible(pkg:String,uid:Int,mode:String,rows:List<RamProcessParser.Row>,states:List<Oom>,services:Set<String>,protected:Set<String>):Boolean{
        if(uid !in 10000..19999||mode !in setOf("smart","deep")||pkg in services||pkg in protected)return false
        fun named(s:String)=s==pkg||s.startsWith(pkg+":")
        val processes=rows.filter{it.uid==uid}
        if(processes.isEmpty()||processes.any{!named(it.name)})return false
        // Reject isolated/unknown child records and ambiguous shared-UID identities.
        val pids=processes.map{it.pid}.toSet()
        if(rows.any{named(it.name)&&it.uid!=uid}||states.any{(named(it.name)||it.uid==uid)&&it.pid !in pids})return false
        val byPid=states.associateBy{it.pid}
        return processes.all{p->
            val o=byPid[p.pid]?:return@all false
            o.name==p.name&&o.uid==uid&&o.cached&&!o.aboveClient&&(mode=="deep"||o.empty)&&
                listOf(o.cur,o.set,o.raw,o.setRaw).all{it!=null&&it in 900..999}
        }
    }
}
