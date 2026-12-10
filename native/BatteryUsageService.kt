package com.qtools.originos

import android.content.Context
import android.os.Binder
import android.os.Process
import org.json.JSONArray
import org.json.JSONObject

/** Since-charge OS accounting, not a QTools recording or a measured full capacity. */
internal object BatteryUsageReader{
    private const val NUM="[0-9]+(?:\\.[0-9]+)?(?:[Ee][+-]?[0-9]+)?"
    private val uidPattern=Regex("^\\s*UID\\s+(-?[0-9]+|u[0-9]+[asi][0-9]+):\\s*($NUM)(?:\\s|$).*",RegexOption.IGNORE_CASE)
    private val component=Regex("^\\s*([a-z][a-z0-9_]+):\\s*($NUM)\\s+apps:\\s*($NUM)(?:\\s|$).*")
    private val capacity=Regex("^Capacity:\\s*($NUM),\\s*Computed drain:\\s*($NUM),\\s*actual drain:\\s*($NUM)(?:\\s|$).*",RegexOption.IGNORE_CASE)
    private val time=Regex("(\\d+)(ms|d|h|m|s)")
    private val summaryPrefixes=listOf("Statistics since last charge:","System starts:","Time on battery:","Time on battery screen off:","Time on battery screen doze:","Battery time remaining:","Estimated screen on time:","Start clock time:","Screen on:","Discharge:","Screen off discharge:","Screen on discharge:","Screen doze discharge:","Amount discharged (lower bound):","Amount discharged (upper bound):","Amount discharged while screen on:","Amount discharged while screen off:","Amount discharged while screen doze:")
    private fun valid(s:String?)=s?.toDoubleOrNull()?.takeIf{it.isFinite()&&it in 0.0..1000000.0}
    private fun millis(s:String):Long?{
        val value=s.trim().removePrefix("+")
        if(!Regex("(?:\\d+(?:ms|d|h|m|s)\\s*)+").matches(value))return null
        var total=0L
        for(m in time.findAll(value)){
            val n=m.groupValues[1].toLongOrNull()?:return null
            val scale=when(m.groupValues[2]){"d"->86400000L;"h"->3600000L;"m"->60000L;"s"->1000L;else->1L}
            if(n>3660L*86400000L/scale)return null
            total+=n*scale
        }
        return total.takeIf{it<=3660L*86400000L}
    }
    private val processState=Regex("(?:^|\\s)(fg|bg|fgs|cached):\\s*($NUM)(?=\\s|$)(?:\\s+\\(([^()]*)\\))?")
    private fun states(header:String):JSONObject{
        val out=JSONObject();val seen=HashSet<String>()
        if(header.endsWith("[line clipped]"))return out
        for(m in processState.findAll(header)){
            val key=m.groupValues[1]
            if(!seen.add(key)){out.remove(key);continue}
            val value=valid(m.groupValues[2])?:continue
            val item=JSONObject().put("mah",value)
            millis(m.groupValues[3])?.let{item.put("ms",it)}
            out.put(key,item)
        }
        return out
    }
    private class Selection{
        private var accounting=false
        private var done=false
        private var global=false
        fun extract(raw:String):String?{
            val s=raw.trim()
            if(s.equals("Estimated power use (mAh):",true)){if(done)return null;accounting=true;return s}
            if(accounting){
                if(s.isEmpty()){accounting=false;done=true;return ""}
                if(s=="Global"){global=true;return s}
                if(s.startsWith("(")){if(global){global=false;return "(screen state subset)"};return null}
                val uid=uidPattern.matchEntire(raw)
                if(uid!=null){global=false;return if(s.endsWith("[line clipped]"))"UID "+uid.groupValues[1]+": "+uid.groupValues[2] else s}
                if(s.startsWith("UID ",true))return "UID invalid"
                val cap=capacity.matchEntire(s)
                if(cap!=null)return "Capacity: "+cap.groupValues[1]+", Computed drain: "+cap.groupValues[2]+", actual drain: "+cap.groupValues[3]
                if(global){
                    val part=component.matchEntire(raw)
                    if(part!=null)return part.groupValues[1]+": "+part.groupValues[2]+" apps: "+part.groupValues[3]
                }
                return null
            }
            return if(!done&&summaryPrefixes.any{s.startsWith(it)}&&!s.endsWith("[line clipped]"))s else null
        }
    }
    internal fun parseStream(reader:java.io.Reader):JSONObject =
        parse(DumpRunner.readSelected(reader,512000,Selection()::extract))

    fun parse(raw:String):JSONObject{
        val rows=JSONArray();val parts=JSONArray();val seen=HashSet<String>();val stats=JSONObject()
        var section=false;var global=false;var found=false;var omitted=0;var duplicates=0;var terminated=false
        fun number(k:String,v:String?){valid(v)?.let{stats.put(k,it)}}
        fun duration(k:String,v:String){millis(v)?.let{stats.put(k,it)}}
        for(line in raw.removeSuffix("\n").lineSequence()){
            val s=line.trim()
            if(s.equals("Estimated power use (mAh):",true)){section=true;found=true;continue}
            if(section){
                if(s.isEmpty()){terminated=true;break}
                if(s=="Global"){global=true;continue}
                val c=capacity.matchEntire(s)
                if(c!=null){number("accountingCapacityMah",c.groupValues[1]);number("computedMah",c.groupValues[2]);number("actualMah",c.groupValues[3]);continue}
                val m=uidPattern.matchEntire(line)
                if(m!=null){
                    global=false
                    val id=m.groupValues[1];val mah=valid(m.groupValues[2])
                    if(mah==null){omitted++;continue}
                    if(!seen.add(id)){duplicates++;continue}
                    if(rows.length()>=500){omitted++;continue}
                    val row=JSONObject().put("uid",id).put("mah",mah)
                    val breakdown=states(s.substringAfter(':').trim())
                    if(breakdown.length()>0)row.put("states",breakdown)
                    rows.put(row);continue
                }
                if(s.startsWith("UID ",true)){omitted++;continue}
                if(s.startsWith("(")){global=false;continue}
                if(global){
                    val p=component.matchEntire(line)?:continue
                    val mah=valid(p.groupValues[2])?:continue
                    if(parts.length()<64)parts.put(JSONObject().put("name",p.groupValues[1]).put("mah",mah))
                }
                continue
            }
            when{
                s.startsWith("Time on battery:")||s.startsWith("Time on battery screen off:")->{
                    val prefix=if(s.startsWith("Time on battery screen off:"))"off"else "battery"
                    val value=s.substringAfter(':').trim()
                    val m=Regex("^(.+?)\\s*\\([^)]*\\) realtime,\\s*(.+?)\\s*\\([^)]*\\) uptime.*").matchEntire(value)
                    if(m!=null){duration(prefix+"Ms",m.groupValues[1]);duration(prefix+"AwakeMs",m.groupValues[2])}
                }
                s.startsWith("Time on battery screen doze:")->duration("dozeMs",s.substringAfter(':').substringBefore('('))
                s.startsWith("Screen on:")->duration("screenOnMs",s.substringAfter(':').substringBefore('('))
                s.startsWith("Battery time remaining:")->duration("remainingMs",s.substringAfter(':'))
                s.startsWith("Estimated screen on time:")->duration("osProjectedOnMs",s.substringAfter(':'))
                s.startsWith("System starts:")->{
                    val m=Regex("^System starts: (\\d+), currently on battery: (true|false)$").matchEntire(s)
                    if(m!=null){number("systemStarts",m.groupValues[1]);stats.put("onBattery",m.groupValues[2]=="true")}
                }
                s.startsWith("Start clock time:")->stats.put("startClock",s.substringAfter(':').trim().take(40))
                s.startsWith("Discharge:")->number("dischargeMah",s.substringAfter(':').trim().substringBefore(' '))
                s.startsWith("Screen off discharge:")->number("offMah",s.substringAfter(':').trim().substringBefore(' '))
                s.startsWith("Screen on discharge:")->number("onMah",s.substringAfter(':').trim().substringBefore(' '))
                s.startsWith("Amount discharged (lower bound):")->number("lowerPct",s.substringAfter(':').trim())
                s.startsWith("Amount discharged (upper bound):")->number("upperPct",s.substringAfter(':').trim())
                s.startsWith("Amount discharged while screen on:")->number("onPct",s.substringAfter(':').trim())
                s.startsWith("Amount discharged while screen off:")->number("offPct",s.substringAfter(':').trim())
            }
        }
        return JSONObject().put("rows",rows).put("components",parts).put("summary",stats).put("period","Android statistics since last charge").put("available",found&&rows.length()>0).put("omitted",omitted).put("complete",terminated&&duplicates==0&&omitted==0)
    }
    fun read():String=DumpRunner(25000,512000).use{
        val started=System.currentTimeMillis();val elapsed=android.os.SystemClock.elapsedRealtime()
        val selected=it.select(listOf("/system/bin/dumpsys","-t","20","batterystats","--charged"),Selection()::extract)
        val result=parse(selected)
        check(result.optBoolean("available")||result.getJSONObject("summary").has("batteryMs")){"Android battery accounting unavailable; refresh after checking Domain access"}
        result.put("readStartedAt",started).put("readStartedElapsed",elapsed).put("readElapsed",android.os.SystemClock.elapsedRealtime()).put("readAt",System.currentTimeMillis()).toString()
    }
}
class BatteryUsageService(private val context:Context):IBatteryUsageService.Stub(){
    override fun usage():String{
        check(Process.myUid()==2000&&Binder.getCallingUid()==context.applicationInfo.uid&&context.applicationInfo.uid/100000==0){"Authorized owner-profile shell required"}
        return BatteryUsageReader.read()
    }
    override fun destroy(){kotlin.system.exitProcess(0)}
}
