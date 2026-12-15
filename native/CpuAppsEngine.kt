package com.qtools.originos

import android.os.Process
import java.io.File
import org.json.JSONArray
import org.json.JSONObject

/** Fixed read-only shell operations. No sampling loops or persistent worker. */
internal object CpuAppsEngine {
    fun read():String{
        check(Process.myUid()==2000){"ADB shell UID required"}
        val cores=HardwareMath.cpuIds(File("/sys/devices/system/cpu/present").bufferedReader().use{it.readLine()}).size
        check(cores>0){"Logical CPU capacity unavailable"}
        // Toybox calculates a fresh CPU delta itself. Request two frames; only use
        // the second, approximately one second long, not the initial warm-up.
        val live=try{
            DumpRunner(3500,1048576).use{runner->
                CpuAppsTopPolicy.parse(runner.run(listOf("/system/bin/top","-b","-n","2","-d","1","-m","2048","-o","PID,UID,%CPU,NAME","-s","3")))
            }
        }catch(_:Exception){null}
        if(live!=null){
            val rows=JSONArray()
            for(row in live)if(row.uid<100000&&row.corePercent>0&&row.corePercent<=cores*100.0)
                rows.put(JSONObject().put("pid",row.pid).put("name",row.name).put("uid",row.uid).put("corePercent",row.corePercent))
            return JSONObject().put("cores",cores).put("intervalMs",1000).put("ageMs",0).put("source","top").put("rows",rows).toString()
        }
        // Some firmware restricts /proc. Retain Android's accounting as a fallback
        // with its real age/window, explicitly marked historical in the UI.
        val sample=DumpRunner(2500,512000).use{runner->
            CpuAppsPolicy.parse(runner.run(listOf("/system/bin/dumpsys","-t","2","cpuinfo")),allowHistorical=true)
        }
        val ps=DumpRunner(1500,512000).use{runner->
            RamProcessParser.parsePs(runner.run(listOf("/system/bin/ps","-A","-o","PID,UID,RSS,NAME")))
        }
        check(ps.any{(it.uid?:-1) in 10000..99999}){"App process visibility restricted"}
        val byPid=ps.associateBy{it.pid}
        val rows=JSONArray()
        for(row in sample.processes){
            val match=byPid[row.pid]?.takeIf{it.name==row.name}?:continue
            val uid=match.uid?:continue
            rows.put(JSONObject().put("pid",row.pid).put("name",row.name).put("uid",uid).put("corePercent",row.corePercent))
        }
        return JSONObject().put("cores",cores).put("intervalMs",sample.intervalMs).put("ageMs",sample.ageMs).put("source","cpuinfo").put("rows",rows).toString()
    }
}
