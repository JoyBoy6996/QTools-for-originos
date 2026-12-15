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
        val sample=DumpRunner(2500,512000).use{runner->
            CpuAppsPolicy.parse(runner.run(listOf("/system/bin/dumpsys","-t","2","cpuinfo")))
        }
        // Correlate current PID, process name and numeric UID before attributing CPU to an app.
        val ps=DumpRunner(1500,512000).use{runner->
            RamProcessParser.parsePs(runner.run(listOf("/system/bin/ps","-A","-o","PID,UID,RSS,NAME")))
        }
        val live=ps.associateBy{it.pid}
        val rows=JSONArray()
        for(row in sample.processes){
            val match=live[row.pid]?.takeIf{it.name==row.name}?:continue
            val uid=match.uid?:continue
            rows.put(JSONObject().put("pid",row.pid).put("name",row.name).put("uid",uid).put("corePercent",row.corePercent))
        }
        return JSONObject().put("cores",cores).put("intervalMs",sample.intervalMs).put("ageMs",sample.ageMs).put("rows",rows).toString()
    }
}
