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
        val pss=try{
            DumpRunner(3000,512000).use{runner->
                RamProcessParser.parsePss(runner.run(listOf("/system/bin/dumpsys","-t","2","meminfo","--oom")),rows)
            }
        }catch(_:Exception){emptyMap<Int,Long>()}
        val list=JSONArray()
        for(row in rows){
            list.put(JSONObject().put("pid",row.pid).put("uid",row.uid?:JSONObject.NULL)
                .put("name",row.name).put("rssKiB",row.rssKiB?:JSONObject.NULL)
                .put("pssKiB",pss[row.pid]?:JSONObject.NULL))
        }
        return JSONObject().put("rows",list).toString()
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
