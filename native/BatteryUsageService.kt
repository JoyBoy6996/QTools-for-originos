package com.qtools.originos

import android.content.Context
import android.os.Binder
import android.os.Process
import org.json.JSONArray
import org.json.JSONObject

/** Only reads the OS's estimated power accounting. Never resets statistics or accepts commands. */
internal object BatteryUsageReader{
    fun parse(raw:String):JSONObject{
        val rows=JSONArray();val seen=HashSet<String>()
        var section=false
        val pattern=Regex("^\\s*(?:Uid|UID)\\s+([A-Za-z0-9]+):\\s*([0-9]+(?:\\.[0-9]+)?(?:[Ee][+-]?[0-9]+)?)(?:\\s|$).*")
        for(line in raw.lineSequence()){
            if(line.contains("Estimated power use (mAh)",true)){section=true;continue}
            if(!section)continue
            if(line.isBlank()&&rows.length()>0)break
            val m=pattern.matchEntire(line)?:continue
            val uid=m.groupValues[1];val mah=m.groupValues[2].toDoubleOrNull()?:continue
            if(mah.isFinite()&&mah>=0&&mah<=1000000&&seen.add(uid)&&rows.length()<250)rows.put(JSONObject().put("uid",uid).put("mah",mah))
        }
        return JSONObject().put("rows",rows).put("period","Android battery accounting period (not QTools session)").put("available",rows.length()>0)
    }
    fun read():String=DumpRunner(6000,2000000).use{parse(it.run(listOf("/system/bin/dumpsys","-t","5","batterystats"))).toString()}
}
class BatteryUsageService(private val context:Context):IBatteryUsageService.Stub(){
    override fun usage():String{
        check(Process.myUid()==2000&&Binder.getCallingUid()==context.applicationInfo.uid&&context.applicationInfo.uid/100000==0){"Authorized owner-profile shell required"}
        return BatteryUsageReader.read()
    }
    override fun destroy(){kotlin.system.exitProcess(0)}
}
