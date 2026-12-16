package com.qtools.originos

import android.os.Process
import org.json.JSONArray
import org.json.JSONObject

/** Fixed, bounded commands only. Never accepts shell text or a PID to terminate. */
internal object RamEngine {
    private fun shell(){check(Process.myUid()==2000){"ADB shell UID required"}}
    fun processes():String{
        shell()
        val rows=DumpRunner(1500,512000).use{runner->
            RamProcessParser.parsePs(runner.run(listOf("/system/bin/ps","-A","-o","PID,UID,RSS,NAME")))
        }
        // OEM formatting or permissions may differ. RSS remains explicitly labelled.
        val dump=runCatching {
            DumpRunner(5500,512000).use{runner->runner.run(listOf("/system/bin/dumpsys","-t","5","meminfo","--oom"))}
        }.getOrNull()
        val pss=dump?.let{RamProcessParser.parsePss(it,rows)}?:emptyMap()
        // Reuse the same bounded dump for physical ZRAM. Never use OEM Used/Lost RAM totals.
        val diagnostics=JSONObject()
        val swap=runCatching{DumpRunner(1000,32000).use{RamDiagnosticsPolicy.swap(it.run(listOf("/system/bin/cat","/proc/meminfo")))}}.getOrNull()
        val zram=dump?.let(RamDiagnosticsPolicy::zram)
        val factor=runCatching{DumpRunner(1000,4096).use{RamDiagnosticsPolicy.factor(it.run(listOf("/system/bin/am","memory-factor","show")))}}.getOrNull()
        val counters=runCatching{DumpRunner(1000,64000).use{RamDiagnosticsPolicy.vmstat(it.run(listOf("/system/bin/cat","/proc/vmstat")))}}.getOrNull().orEmpty()
        diagnostics.put("swapTotalKiB",swap?.totalKiB?:JSONObject.NULL).put("swapUsedKiB",swap?.usedKiB?:JSONObject.NULL)
            .put("zramPhysicalKiB",zram?.physicalKiB?:JSONObject.NULL).put("zramLogicalKiB",zram?.logicalKiB?:JSONObject.NULL)
            .put("zramTotalKiB",zram?.totalKiB?:JSONObject.NULL).put("factor",factor?:JSONObject.NULL)
            .put("counters",JSONObject(counters)).put("sampledElapsedMs",android.os.SystemClock.elapsedRealtime())
        val list=JSONArray()
        for(row in rows){
            list.put(JSONObject().put("pid",row.pid).put("uid",row.uid?:JSONObject.NULL)
                .put("name",row.name).put("rssKiB",row.rssKiB?:JSONObject.NULL)
                .put("pssKiB",pss[row.pid]?:JSONObject.NULL))
        }
        return JSONObject().put("rows",list).put("diagnostics",diagnostics).toString()
    }
    fun boost():String{
        shell()
        return DumpRunner(5000,8192).use{runner->
            check(runner.run(listOf("/system/bin/am","get-current-user")).trim()=="0"){"Android owner profile must be active"}
            val output=runner.run(listOf("/system/bin/am","kill-all"))
            check(!output.contains("Error:",true)&&!output.contains("Exception",true)&&!output.contains("Permission Denial",true)){"Quick Boost command reported an error"}
            "Accepted"
        }
    }
}
