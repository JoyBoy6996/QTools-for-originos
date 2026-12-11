package com.qtools.originos

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/** Only compare complete, same-epoch snapshots. Never normalize to device discharge. */
internal object SessionUsageMath {
    const val MAX_BOUNDARY_MS=30_000L
    fun unavailable(reason:String)=JSONObject().put("status","unavailable").put("reason",reason)
    fun valid(s:JSONObject):Boolean{
        val summary=s.optJSONObject("summary")?:return false
        val start=s.optLong("readStartedAt",-1);val end=s.optLong("readAt",-1)
        val elapsed=s.optLong("readElapsed",-1)-s.optLong("readStartedElapsed",-1)
        return s.optBoolean("available")&&s.optBoolean("complete")&&s.optInt("omitted",-1)==0&&
            (s.optJSONArray("rows")?.length()?:0) in 1..500&&summary.optString("startClock").matches(Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}-[0-9]{2}-[0-9]{2}-[0-9]{2}"))&&
            summary.has("systemStarts")&&summary.opt("onBattery") is Boolean&&summary.optLong("batteryMs",-1)>=0&&
            summary.optDouble("accountingCapacityMah",0.0)>0&&start>0&&end-start in 0..MAX_BOUNDARY_MS&&
            s.optLong("readStartedElapsed",-1)>=0&&elapsed in 0..MAX_BOUNDARY_MS&&abs(end-start-elapsed)<=2000
    }
    fun baseline(s:JSONObject,boundary:Long)=valid(s)&&s.getJSONObject("summary").optBoolean("onBattery")&&
        s.optLong("readStartedAt")>=boundary&&s.optLong("readAt")-boundary in 0..MAX_BOUNDARY_MS
    fun partialBaseline(s:JSONObject,session:JSONObject)=valid(s)&&
        s.getJSONObject("summary").optBoolean("onBattery")&&
        session.optLong("startWall",-1)>0&&s.optLong("readStartedAt")>=session.optLong("startWall")
    fun shouldRebase(a:JSONObject,b:JSONObject,session:JSONObject,result:JSONObject):Boolean=
        result.optString("status")!="ready"&&partialBaseline(b,session)&&
        b.optLong("readAt")-a.optLong("readAt")>=60_000
    private val stateKeys=listOf("fg","bg","fgs","cached")
    /** Missing and revised estimates are unknown; never normalize states to the total. */
    internal fun stateDelta(old:JSONObject,next:JSONObject,total:Double,batteryMs:Long):JSONObject{
        val a=old.optJSONObject("states")?:return JSONObject()
        val b=next.optJSONObject("states")?:return JSONObject()
        val out=JSONObject()
        var sum=0.0;var count=0
        for(key in stateKeys){
            val x=a.optJSONObject(key)?:continue
            val y=b.optJSONObject(key)?:continue
            val item=JSONObject()
            val v=x.optDouble("mah",Double.NaN);val w=y.optDouble("mah",Double.NaN)
            val d=w-v
            if(v.isFinite()&&w.isFinite()&&v>=0&&w>=0&&d.isFinite()&&d>=0){
                item.put("mah",d);sum+=d;count++
            }
            val t=x.optLong("ms",-1);val u=y.optLong("ms",-1)
            if(t>=0&&u>=t&&u-t<=batteryMs)item.put("ms",u-t)
            if(item.length()>0)out.put(key,item)
        }
        if(sum>total+1e-9){
            for(key in stateKeys){
                val item=out.optJSONObject(key)?:continue
                item.remove("mah")
                if(item.length()==0)out.remove(key)
            }
            out.put("inconsistent",true)
        }else if(count==stateKeys.size&&total>=sum){
            out.put("otherMah",total-sum)
        }
        return out
    }
    fun compare(a:JSONObject,b:JSONObject,session:JSONObject,final:Boolean):JSONObject{
        if(!partialBaseline(a,session)||!valid(b))return unavailable("Complete accounting snapshots unavailable")
        val x=a.getJSONObject("summary");val y=b.getJSONObject("summary")
        if(x.optString("startClock")!=y.optString("startClock")||x.optLong("systemStarts")!=y.optLong("systemStarts")||
            x.optDouble("accountingCapacityMah")!=y.optDouble("accountingCapacityMah")||a.optString("provider")!=b.optString("provider"))
            return unavailable("Android accounting period changed")
        val from=a.getLong("readAt");val to=b.getLong("readAt")
        val span=to-from;val elapsed=b.getLong("readElapsed")-a.getLong("readElapsed")
        val end=if(final)session.optLong("endWall")else to
        if(span<60_000||abs(span-elapsed)>2000||b.getLong("readStartedAt")<from||
            (final&&(b.getLong("readStartedAt")<end||to-end !in 0..MAX_BOUNDARY_MS))||
            (!final&&!y.optBoolean("onBattery")))
            return unavailable("Snapshot timing does not match this session")
        val expected=minOf(end,to)-from
        val batteryDelta=y.getLong("batteryMs")-x.getLong("batteryMs")
        if(expected<=0||batteryDelta<=0||abs(batteryDelta-expected)>MAX_BOUNDARY_MS)
            return unavailable("Battery accounting coverage does not match this session")
        fun rows(s:JSONObject):Map<String,JSONObject>{
            val r=s.getJSONArray("rows");return (0 until r.length()).associate{val row=r.getJSONObject(it);row.getString("uid") to row}
        }
        val before=rows(a);val after=rows(b);val result=ArrayList<JSONObject>()
        var revised=0;var unmatched=0;var total=0.0
        for(uid in before.keys+after.keys){
            val old=before[uid];val next=after[uid]
            if(old==null||next==null||old.optString("identity")!=next.optString("identity")){unmatched++;continue}
            val d=next.optDouble("mah",Double.NaN)-old.optDouble("mah",Double.NaN)
            if(!d.isFinite()||d<0){revised++;continue}
            if(d==0.0)continue
            total+=d
            val row=JSONObject().put("uid",uid).put("mah",d).put("label",next.optString("label","UID "+uid))
                .put("packageName",next.optString("packageName",""))
            val states=stateDelta(old,next,d,batteryDelta)
            if(states.length()>0)row.put("states",states)
            result.add(row)
        }
        val sorted=JSONArray()
        for(r in result.sortedByDescending{it.getDouble("mah")})sorted.put(r.put("share",100*r.getDouble("mah")/total))
        return JSONObject().put("status","ready").put("rows",sorted).put("from",from).put("to",to)
            .put("final",final&&baseline(a,session.optLong("startWall"))).put("revised",revised).put("unmatched",unmatched).put("total",total)
    }
}

/** One bounded, low-priority worker; no periodic jobs. Callback always returns to engine. */
internal class BatterySessionUsage(private val context:Context){
    private val access=ToolsAccess(context,BatteryUsageService::class.java,"battery_session_usage"){IBatteryUsageService.Stub.asInterface(it)}
    private val worker=ThreadPoolExecutor(1,1,15,TimeUnit.SECONDS,ArrayBlockingQueue<Runnable>(1)){r->
        Thread({android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);r.run()},"qtools-session-usage")
    }.apply{allowCoreThreadTimeOut(true)}
    fun collect(done:(JSONObject?)->Unit):Boolean{
        return try{
            worker.execute{
                var result:JSONObject?=null
                try{
                    check(android.os.Process.myUid()/100000==0)
                    val daemon=DaemonProvider.selected(context)
                    val raw=if(daemon)DaemonClient(context).call("battery.usage",timeoutOverrideMs=30000)else access.get().usage()
                    val data=JSONObject(raw).put("provider",if(daemon)"domain"else "shizuku")
                    check(SessionUsageMath.valid(data))
                    resolve(data)
                    data.remove("components");data.remove("period")
                    result=data
                }catch(_:Exception){}finally{try{access.idleAfter(0)}catch(_:Exception){};done(result)}
            }
            true
        }catch(_:java.util.concurrent.RejectedExecutionException){false}
    }
    @Suppress("DEPRECATION")
    private fun resolve(data:JSONObject){
        val pm=context.packageManager
        val apps=pm.getInstalledPackages(0).filter{it.applicationInfo!=null}.groupBy{it.applicationInfo!!.uid}
        val rows=data.getJSONArray("rows")
        for(i in 0 until rows.length()){
            val r=rows.getJSONObject(i);val name=r.getString("uid")
            val m=Regex("u0a(\\d+)").matchEntire(name)
            val uid=name.toIntOrNull()?:m?.groupValues?.get(1)?.toIntOrNull()?.takeIf{it in 0..89999}?.plus(10000)
            val packages=uid?.let{apps[it]}.orEmpty()
            if(packages.isNotEmpty())r.put("identity",packages.map{it.packageName+":"+it.firstInstallTime}.sorted().joinToString("|"))
            val app=packages.singleOrNull()?.applicationInfo
            val label=when{
                uid==0->"System UID 0"
                uid==1000->"Android system"
                uid==2000->"Shell / privileged processes"
                packages.size>1->"Shared UID "+name
                app!=null->try{app.loadLabel(pm).toString().take(120)}catch(_:Exception){app.packageName}
                else->"UID "+name
            }
            r.put("label",label)
            if(app!=null&&uid!=null&&uid in 10000..99999)r.put("packageName",app.packageName)
        }
    }
}
