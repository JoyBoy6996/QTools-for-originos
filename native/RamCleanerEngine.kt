package com.qtools.originos

import android.os.Process
import org.json.JSONArray
import org.json.JSONObject

/** Per-request bounded engine. No free-form commands, PID kills, or app-data changes. */
internal object RamCleanerEngine {
    private fun owner(r:DumpRunner){
        check(Process.myUid()==2000&&r.run(listOf("/system/bin/am","get-current-user")).trim()=="0"){"Owner shell required"}
    }
    private fun validPackage(pkg:String)=pkg.length in 1..300&&PackagePolicy.validPackage.matches(pkg)
    private fun protected(raw:JSONArray):Set<String>{
        require(raw.length()<=512)
        return (0 until raw.length()).map{raw.getString(it).also{p->require(validPackage(p))}}.toSet()
    }
    private data class Snapshot(val rows:List<RamProcessParser.Row>,val oom:List<RamCleanPolicy.Oom>,val services:Set<String>)
    private fun ps(r:DumpRunner)=RamProcessParser.parsePs(r.run(listOf("/system/bin/ps","-A","-o","PID,UID,RSS,NAME")))
    private fun snapshot(r:DumpRunner):Snapshot{
        val services=r.select(listOf("/system/bin/dumpsys","-t","5","activity","services")){line->
            line.takeIf{it.contains("ACTIVITY MANAGER SERVICES")||it.contains("ServiceRecord{")||it.contains("Permission Denial",true)||it.contains("DUMP TIMEOUT",true)}
        }
        val states=r.run(listOf("/system/bin/dumpsys","-t","5","activity","oom"))
        return Snapshot(ps(r),RamCleanPolicy.oom(states),RamCleanPolicy.services(services))
    }
    private fun mode(value:String)=value.also{require(it in setOf("smart","deep")){"Unknown cleaning mode"}}
    fun scan(packages:PackageService,raw:String):String{
        val a=JSONObject(raw);require(a.length()==2)
        val mode=mode(a.getString("mode"));val protected=protected(a.getJSONArray("protected"))
        val eligible=packages.ramEligible()
        return DumpRunner(6000,1_000_000).use{r->
            owner(r);val s=snapshot(r)
            val candidates=eligible.entries.filter{(p,u)->RamCleanPolicy.eligible(p,u,mode,s.rows,s.oom,s.services,protected)}
                .map{(p,u)->
                    val rows=s.rows.filter{it.uid==u}
                    val rss=if(rows.all{it.rssKiB!=null})rows.sumOf{it.rssKiB!!}else null
                    JSONObject().put("pkg",p).put("uid",u).put("rssKiB",rss?:JSONObject.NULL)
                }.sortedByDescending{it.optLong("rssKiB",-1)}
            JSONObject().put("rows",JSONArray(candidates.take(64))).put("eligibleCount",candidates.size).toString()
        }
    }
    fun clean(packages:PackageService,raw:String):String{
        val a=JSONObject(raw);require(a.length()==3)
        val pkg=a.getString("pkg");require(validPackage(pkg))
        val mode=mode(a.getString("mode"));val protected=protected(a.getJSONArray("protected"))
        val started=android.os.SystemClock.elapsedRealtime()
        val uid=packages.ramEligible()[pkg]?:return JSONObject().put("status","skipped").put("message","Protected or ineligible package").toString()
        return DumpRunner(6000,1_000_000).use{r->
            owner(r);val s=snapshot(r)
            if(!RamCleanPolicy.eligible(pkg,uid,mode,s.rows,s.oom,s.services,protected))
                return@use JSONObject().put("status","skipped").put("message","No longer safely cached, or already stopped").toString()
            owner(r)
            // Recheck the complete running PID/UID/name set immediately before sending the package request.
            val prior=s.rows.filter{it.uid==uid}
            val latest=snapshot(r)
            val live=latest.rows.filter{it.uid==uid}
            if(live.map{it.pid to it.name}.toSet()!=prior.map{it.pid to it.name}.toSet()||
                !RamCleanPolicy.eligible(pkg,uid,mode,latest.rows,latest.oom,latest.services,protected))
                return@use JSONObject().put("status","skipped").put("message","Process identity or eligibility changed; scan again").toString()
            owner(r)
            check(android.os.SystemClock.elapsedRealtime()-started<30000L){"Preflight expired; no cleaning request sent"}
            val cmd=if(mode=="deep")"force-stop" else "kill"
            val output=r.run(listOf("/system/bin/am",cmd,"--user","0",pkg))
            check(!output.contains("Error:",true)&&!output.contains("Exception",true)&&!output.contains("Permission Denial",true)){"Cleaning request rejected"}
            Thread.sleep(500)
            val after=ps(r).filter{it.uid==uid}
            val stopped=if(mode=="deep")runCatching{
                val state=r.select(listOf("/system/bin/dumpsys","-t","5","package",pkg)){line->line.takeIf{it.trimStart().startsWith("User 0:")&&it.contains("stopped=")}}
                val lines=state.lineSequence().filter{it.contains("stopped=")}.toList()
                if(lines.size==1)Regex("\\bstopped=(true|false)\\b").find(lines.single())?.groupValues?.get(1)=="true" else false
            }.getOrDefault(false)else false
            val status=if(after.isEmpty()&&(mode=="smart"||stopped))"terminated" else "accepted"
            JSONObject().put("status",status).put("beforeCount",prior.size).put("afterCount",after.size)
                .put("packageStopped",if(mode=="deep")stopped else JSONObject.NULL)
                .put("message",if(status=="terminated")"No matching process observed after request" else "Request accepted; final stopped state not verified").toString()
        }
    }
}
