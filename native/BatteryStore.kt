package com.qtools.originos

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** Private incremental database, accessed exclusively on BatteryEngine's serial handler. */
internal class BatteryStore(context:Context):SQLiteOpenHelper(context,"battery_history.db",null,4) {
    override fun onConfigure(db:SQLiteDatabase){db.setForeignKeyConstraintsEnabled(true)}
    override fun onCreate(db:SQLiteDatabase){
        db.execSQL("CREATE TABLE sessions(id TEXT PRIMARY KEY,plugged INTEGER NOT NULL,startWall INTEGER NOT NULL,endWall INTEGER NOT NULL,startPct INTEGER,endPct INTEGER,startMah REAL,endMah REAL,onMs INTEGER NOT NULL DEFAULT 0,offMs INTEGER NOT NULL DEFAULT 0,sleepMs INTEGER NOT NULL DEFAULT 0,onPct REAL NOT NULL DEFAULT 0,offPct REAL NOT NULL DEFAULT 0,pctCoverageMs INTEGER NOT NULL DEFAULT 0,chargeMah REAL NOT NULL DEFAULT 0,chargeCoverageMs INTEGER NOT NULL DEFAULT 0,energyWh REAL NOT NULL DEFAULT 0,powerMs INTEGER NOT NULL DEFAULT 0,peakW REAL,tempMax REAL,state TEXT NOT NULL,estimate REAL)")
        db.execSQL("CREATE TABLE points(seq INTEGER PRIMARY KEY AUTOINCREMENT,session TEXT NOT NULL REFERENCES sessions(id) ON DELETE CASCADE,elapsed INTEGER NOT NULL,wall INTEGER NOT NULL,level INTEGER,watts REAL,temp REAL,screenOn INTEGER NOT NULL,onMs INTEGER,offMs INTEGER,sleepMs INTEGER,usedPct REAL,chargeDelta REAL,energyWh REAL,powerMs INTEGER)")
        db.execSQL("CREATE INDEX battery_points_session ON points(session,seq)")
        db.execSQL("CREATE INDEX battery_session_wall ON sessions(startWall)")
        db.execSQL("CREATE INDEX battery_points_wall ON points(wall)")
        createUsage(db)
        createContinuity(db)
    }
    override fun onUpgrade(db:SQLiteDatabase,oldVersion:Int,newVersion:Int){
        check(oldVersion in 1..3&&newVersion==4){"Unsupported battery history migration"}
        if(oldVersion==1){
        for(column in listOf("onMs INTEGER","offMs INTEGER","sleepMs INTEGER","usedPct REAL","chargeDelta REAL","energyWh REAL","powerMs INTEGER"))db.execSQL("ALTER TABLE points ADD COLUMN "+column)
        db.execSQL("CREATE INDEX IF NOT EXISTS battery_points_wall ON points(wall)")
        }
        if(oldVersion<3)createUsage(db)
        createContinuity(db)
    }
    private fun createContinuity(db:SQLiteDatabase){
        for(column in listOf("gapCount INTEGER NOT NULL DEFAULT 0","gapMs INTEGER NOT NULL DEFAULT 0","gapReason TEXT","originElapsed INTEGER","lastElapsed INTEGER","bootCount INTEGER","resumeEligible INTEGER NOT NULL DEFAULT 0"))db.execSQL("ALTER TABLE sessions ADD COLUMN "+column)
    }
    private fun createUsage(db:SQLiteDatabase){
        db.execSQL("CREATE TABLE session_usage(session TEXT PRIMARY KEY REFERENCES sessions(id) ON DELETE CASCADE,baseline TEXT,result TEXT)")
    }
    fun usage(id:String,key:String):JSONObject?{
        require(key=="baseline"||key=="result")
        return readableDatabase.rawQuery("SELECT "+key+" FROM session_usage WHERE session=?",arrayOf(id)).use{if(it.moveToFirst()&&!it.isNull(0))JSONObject(it.getString(0))else null}
    }
    fun saveUsage(id:String,key:String,data:JSONObject?,discardBaseline:Boolean=false){
        require(key=="baseline"||key=="result")
        val encoded=data?.toString();require(encoded==null||encoded.length<=256000)
        val db=writableDatabase;db.beginTransaction()
        try{
            if(session(id)!=null){
                db.execSQL("INSERT OR IGNORE INTO session_usage(session) VALUES(?)",arrayOf(id))
                db.update("session_usage",ContentValues().apply{put(key,encoded);if(discardBaseline)putNull("baseline")},"session=?",arrayOf(id))
            }
            db.setTransactionSuccessful()
        }finally{db.endTransaction()}
    }
    fun recover(){val db=writableDatabase;db.beginTransaction();try{
        db.execSQL("UPDATE session_usage SET baseline=NULL WHERE session IN (SELECT id FROM sessions WHERE state='active')")
        db.execSQL("UPDATE sessions SET state='interrupted',gapReason='Service/process restarted' WHERE state='active'");db.setTransactionSuccessful()
    }finally{db.endTransaction()}}
    private fun ContentValues.number(key:String,value:Double?){if(value==null)putNull(key)else put(key,value)}
    private fun ContentValues.level(key:String,value:Int?){if(value==null)putNull(key)else put(key,value)}
    private fun append(db:SQLiteDatabase,id:String,s:BatteryMath.Sample,elapsed:Long,d:BatteryMath.Delta?=null){
        db.insertOrThrow("points",null,ContentValues().apply{
            put("session",id);put("elapsed",elapsed);put("wall",s.wall);level("level",s.level);number("watts",s.watts);number("temp",s.temp);put("screenOn",if(s.on)1 else 0)
            if(d!=null){put("onMs",d.onMs);put("offMs",d.offMs);put("sleepMs",d.sleepMs);number("usedPct",d.usedPct);number("chargeDelta",d.dischargeMah);number("energyWh",d.energyWh);put("powerMs",d.powerMs)}
        })
    }
    fun begin(s:BatteryMath.Sample,boot:Int=-1):String{
        val id=UUID.randomUUID().toString();val db=writableDatabase
        db.beginTransaction()
        try{
            db.execSQL("UPDATE sessions SET resumeEligible=0 WHERE resumeEligible=1")
            db.insertOrThrow("sessions",null,ContentValues().apply{
                put("originElapsed",s.elapsed);put("lastElapsed",s.elapsed);put("bootCount",boot);put("resumeEligible",1)
                put("id",id);put("plugged",if(s.plugged)1 else 0);put("startWall",s.wall);put("endWall",s.wall);level("startPct",s.level);level("endPct",s.level);number("startMah",s.chargeMah);number("endMah",s.chargeMah);number("peakW",s.watts?.takeIf{if(s.plugged)it>=0 else it<=0}?.let{kotlin.math.abs(it)});number("tempMax",s.temp);put("state","active")
            })
            append(db,id,s,0);db.setTransactionSuccessful()
        }finally{db.endTransaction()}
        return id
    }
    fun advance(id:String,s:BatteryMath.Sample,d:BatteryMath.Delta,elapsed:Long){
        val db=writableDatabase;db.beginTransaction()
        try{
            db.execSQL("UPDATE sessions SET endWall=MAX(endWall,?),endPct=?,endMah=?,lastElapsed=?,onMs=onMs+?,offMs=offMs+?,sleepMs=sleepMs+?,onPct=onPct+?,offPct=offPct+?,pctCoverageMs=pctCoverageMs+?,chargeMah=chargeMah+?,chargeCoverageMs=chargeCoverageMs+?,energyWh=energyWh+?,powerMs=powerMs+?,peakW=CASE WHEN ? IS NULL THEN peakW WHEN peakW IS NULL THEN ? ELSE MAX(peakW,?) END,tempMax=CASE WHEN ? IS NULL THEN tempMax WHEN tempMax IS NULL THEN ? ELSE MAX(tempMax,?) END WHERE id=? AND state='active'",
                arrayOf<Any?>(s.wall,s.level,s.chargeMah,s.elapsed,d.onMs,d.offMs,d.sleepMs,if(d.onMs>0)d.usedPct?:0.0 else 0.0,if(d.offMs>0)d.usedPct?:0.0 else 0.0,if(d.usedPct!=null)d.duration else 0L,d.dischargeMah?:0.0,if(d.dischargeMah!=null)d.duration else 0L,d.energyWh?:0.0,d.powerMs,s.watts?.takeIf{if(s.plugged)it>=0 else it<=0}?.let{kotlin.math.abs(it)},s.watts?.takeIf{if(s.plugged)it>=0 else it<=0}?.let{kotlin.math.abs(it)},s.watts?.takeIf{if(s.plugged)it>=0 else it<=0}?.let{kotlin.math.abs(it)},s.temp,s.temp,s.temp,id))
            append(db,id,s,elapsed,d);db.setTransactionSuccessful()
        }finally{db.endTransaction()}
    }
    fun finish(id:String,complete:Boolean,stopped:Boolean=false){
        val db=writableDatabase
        db.beginTransaction()
        try{
            db.update("sessions",ContentValues().apply{put("state",if(complete)"completed"else if(stopped)"stopped"else "interrupted");putNull("estimate");put("resumeEligible",0)},"id=? AND state='active'",arrayOf(id))
            db.setTransactionSuccessful()
        }finally{db.endTransaction()}
    }
    /** Append a new anchor, not an attributed interval. */
    fun gap(id:String,s:BatteryMath.Sample,elapsed:Long,missing:Long,reason:String){
        val db=writableDatabase;db.beginTransaction()
        try{
            db.execSQL("UPDATE sessions SET state='active',endWall=MAX(endWall,?),endPct=?,endMah=?,lastElapsed=?,gapCount=gapCount+1,gapMs=gapMs+?,gapReason=? WHERE id=? AND resumeEligible=1",
                arrayOf<Any?>(s.wall,s.level,s.chargeMah,s.elapsed,missing.coerceAtLeast(0),reason,id))
            append(db,id,s,elapsed)
            db.execSQL("UPDATE session_usage SET baseline=NULL WHERE session=?",arrayOf(id))
            db.setTransactionSuccessful()
        }finally{db.endTransaction()}
    }
    fun pause(id:String,reason:String){
        val db=writableDatabase;db.beginTransaction()
        try{
            db.update("sessions",ContentValues().apply{put("state","interrupted");put("gapReason",reason)},"id=? AND state='active'",arrayOf(id))
            db.execSQL("UPDATE session_usage SET baseline=NULL WHERE session=?",arrayOf(id))
            db.setTransactionSuccessful()
        }finally{db.endTransaction()}
    }
    fun abandonRecovery(){
        writableDatabase.execSQL("UPDATE sessions SET resumeEligible=0 WHERE resumeEligible=1 AND state!='active'")
    }
    fun resume(s:BatteryMath.Sample,boot:Int):Pair<String,Long>?{
        val candidate=readableDatabase.rawQuery("SELECT * FROM sessions WHERE resumeEligible=1 AND state='interrupted' ORDER BY endWall DESC LIMIT 1",null).use{if(it.moveToFirst())row(it)else null}?:return null
        val key=candidate.getString("id")
        val last=candidate.optLong("lastElapsed",-1);val origin=candidate.optLong("originElapsed",-1)
        val level=candidate.optInt("endPct",-1).takeIf{it in 0..100}
        if(origin<0||origin>last||!BatteryMath.canResume(boot,candidate.optInt("bootCount",-1),last,candidate.optLong("endWall"),level,candidate.optInt("plugged")==1,s)){
            abandonRecovery();return null
        }
        gap(key,s,s.elapsed-origin,s.elapsed-last,candidate.optString("gapReason","").takeIf{it.isNotBlank()}?:"Service/process restarted")
        return key to origin
    }
    private fun row(c:Cursor):JSONObject{
        val out=JSONObject()
        for(i in 0 until c.columnCount)out.put(c.getColumnName(i),when(c.getType(i)){Cursor.FIELD_TYPE_NULL->JSONObject.NULL;Cursor.FIELD_TYPE_INTEGER->c.getLong(i);Cursor.FIELD_TYPE_FLOAT->c.getDouble(i);else->c.getString(i)})
        return out
    }
    fun session(id:String):JSONObject?=readableDatabase.rawQuery("SELECT * FROM sessions WHERE id=?",arrayOf(id)).use{if(it.moveToFirst())row(it)else null}
    /** Read existing interval counters only when the user has confirmed a matching reference. */
    fun addDrainCounters(s:JSONObject,reference:Int):JSONObject{
        if(reference !in 500..30000||s.optInt("plugged",-1)!=0)return s
        val id=s.optString("id")
        if(id.isBlank())return s
        readableDatabase.rawQuery("SELECT "+drainColumns+" FROM points p WHERE p.session=?",arrayOf(id)).use{c->
            if(c.moveToFirst()){val values=row(c);for(key in listOf("onChargeMah","offChargeMah","onChargeMs","offChargeMs"))s.put(key,values.opt(key)?:JSONObject.NULL)}
        }
        return s
    }
    private val drainColumns="COALESCE(SUM(CASE WHEN p.onMs>0 THEN p.chargeDelta ELSE 0 END),0) AS onChargeMah,COALESCE(SUM(CASE WHEN p.offMs>0 THEN p.chargeDelta ELSE 0 END),0) AS offChargeMah,COALESCE(SUM(CASE WHEN p.chargeDelta IS NOT NULL THEN p.onMs ELSE 0 END),0) AS onChargeMs,COALESCE(SUM(CASE WHEN p.chargeDelta IS NOT NULL THEN p.offMs ELSE 0 END),0) AS offChargeMs"
    fun history(plugged:Boolean,selected:String?,reference:Int=0):JSONObject{
        val db=readableDatabase;val a=JSONArray()
        if(selected==null)db.rawQuery("SELECT id,plugged,startWall,endWall,startPct,endPct,onMs,offMs,state,gapCount FROM sessions WHERE plugged=? ORDER BY startWall DESC LIMIT 2000",arrayOf(if(plugged)"1"else "0")).use{while(it.moveToNext())a.put(row(it))}
        val item=selected?.let{session(it)}?.takeIf{it.optInt("plugged")==if(plugged)1 else 0}
        if(item!=null){
            item.put("summary",BatteryNotice.sessionSummary(item))
            if(!plugged){val key=item.getString("id");val result=usage(key,"result");if(result!=null)item.put("appUsage",result)else if(item.optInt("gapCount")>0)item.put("appUsage",SessionUsageMath.unavailable("No saved app snapshot before tracking interruption"));item.put("canRefreshUsage",item.optString("state")=="active"&&item.optInt("gapCount")==0&&usage(key,"baseline")!=null)}
        }
        return JSONObject().put("sessions",a).put("selected",item?:JSONObject.NULL).put("points",JSONArray()).put("pointLimit",0)
    }
    fun period(cutoff:Long,now:Long):JSONObject{
        require(cutoff>=0&&now>=cutoff&&now-cutoff<=32*86400000L)
        val db=readableDatabase
        val where="s.plugged=0 AND s.state!='imported' AND p.wall>=? AND p.wall<=? AND p.wall-(p.onMs+p.offMs)>=? AND p.onMs IS NOT NULL"
        val args=arrayOf(cutoff.toString(),now.toString(),cutoff.toString())
        val summary=db.rawQuery("SELECT COALESCE(SUM(p.onMs),0) AS onMs,COALESCE(SUM(p.offMs),0) AS offMs,COALESCE(SUM(p.sleepMs),0) AS sleepMs,COALESCE(SUM(CASE WHEN p.onMs>0 THEN p.usedPct ELSE 0 END),0) AS onPct,COALESCE(SUM(CASE WHEN p.offMs>0 THEN p.usedPct ELSE 0 END),0) AS offPct,COALESCE(SUM(CASE WHEN p.usedPct IS NOT NULL THEN p.onMs+p.offMs ELSE 0 END),0) AS pctCoverageMs,COALESCE(SUM(p.chargeDelta),0) AS chargeMah,COALESCE(SUM(CASE WHEN p.chargeDelta IS NOT NULL THEN p.onMs+p.offMs ELSE 0 END),0) AS chargeCoverageMs,COALESCE(SUM(p.energyWh),0) AS energyWh,COALESCE(SUM(p.powerMs),0) AS powerMs,"+drainColumns+" FROM points p JOIN sessions s ON s.id=p.session WHERE "+where,args).use{it.moveToFirst();row(it)}
        val points=JSONArray()
        db.rawQuery("SELECT * FROM (SELECT p.wall-? AS elapsed,p.wall,p.level,p.watts,p.temp,p.screenOn,p.session AS segment FROM points p JOIN sessions s ON s.id=p.session WHERE s.plugged=0 AND s.state!='imported' AND p.wall BETWEEN ? AND ? ORDER BY p.seq DESC LIMIT 500) ORDER BY wall",arrayOf(cutoff.toString(),cutoff.toString(),now.toString())).use{while(it.moveToNext())points.put(row(it))}
        summary.put("id","period").put("plugged",0).put("startWall",cutoff).put("endWall",now).put("state","tracked intervals").put("startPct",JSONObject.NULL).put("endPct",JSONObject.NULL)
        return JSONObject().put("summary",summary).put("points",points)
    }
    fun chargeEta(id:String,level:Int):Long?{
        if(level !in 0..99)return null
        val rows=readableDatabase.rawQuery("SELECT elapsed,level FROM points WHERE session=? AND level IS NOT NULL ORDER BY seq DESC LIMIT 120",arrayOf(id)).use{c->
            val a=ArrayList<Pair<Long,Int>>()
            while(c.moveToNext())a.add(c.getLong(0) to c.getInt(1))
            a.asReversed().toList()
        }
        return BatteryMath.chargeEta(rows,level,100)
    }
    fun estimates():JSONArray{
        val a=JSONArray()
        readableDatabase.rawQuery("SELECT startWall,estimate FROM sessions WHERE estimate IS NOT NULL AND state='completed' ORDER BY startWall DESC LIMIT 60",null).use{while(it.moveToNext())a.put(row(it))}
        return a
    }
    fun throughput():JSONObject=readableDatabase.rawQuery("SELECT COALESCE(SUM(chargeMah),0) AS mah,COALESCE(SUM(chargeCoverageMs),0) AS coverageMs FROM sessions WHERE plugged=0 AND state!='imported'",null).use{it.moveToFirst();row(it)}
    fun prune(){
        val db=writableDatabase
        db.delete("sessions","state!='active' AND endWall<?",arrayOf(BatteryMath.retentionCutoff(System.currentTimeMillis()).toString()))
        // Additional storage bounds apply within the rolling retention window.
        db.execSQL("DELETE FROM sessions WHERE state!='active' AND id IN (SELECT id FROM sessions WHERE state!='active' ORDER BY startWall DESC LIMIT -1 OFFSET 2000)")
        // Drop oldest completed sessions only when the retained sample count is excessive.
        val count=db.rawQuery("SELECT COUNT(*) FROM points",null).use{it.moveToFirst();it.getLong(0)}
        if(count>200000)db.execSQL("DELETE FROM sessions WHERE state!='active' AND id IN (SELECT session FROM points ORDER BY seq LIMIT ?)",arrayOf<Any>(count-200000))
    }
    fun clear(){writableDatabase.delete("sessions",null,null)}
    fun backup(file:java.io.File){
        val db=readableDatabase
        var count=0L
        file.bufferedWriter().use{w->
            w.write("{\"version\":2,\"sessions\":[")
            var first=true
            db.rawQuery("SELECT * FROM sessions WHERE state!='active' ORDER BY startWall",null).use{c->
                while(c.moveToNext()){
                    val session=row(c)
                    if(!first)w.write(",");first=false
                    w.write("{\"session\":");w.write(session.toString());w.write(",\"points\":[")
                    var firstPoint=true
                    db.rawQuery("SELECT elapsed,wall,level,watts,temp,screenOn,onMs,offMs,sleepMs,usedPct,chargeDelta,energyWh,powerMs FROM points WHERE session=? ORDER BY seq",arrayOf(session.getString("id"))).use{p->
                        while(p.moveToNext()){
                            count++;check(count<=100000){"Backup exceeds 100,000 samples; export individual sessions"}
                            if(!firstPoint)w.write(",");firstPoint=false;w.write(row(p).toString())
                        }
                    }
                    w.write("]}")
                }
            }
            w.write("]}")
        }
        check(file.length()<=20*1024*1024){"Backup exceeds 20 MiB; export individual sessions"}
    }
    /** Import user-selected backups transactionally. Never replace an existing ID or trust imported capacity estimates. */
    fun restore(root:JSONObject):Int{
        require(root.getInt("version")==2){"Unsupported backup format"}
        val items=root.getJSONArray("sessions");require(items.length()<=2000)
        val db=writableDatabase;var inserted=0;var pointCount=0
        fun n(o:JSONObject,k:String,lo:Double,hi:Double,nullable:Boolean=false):Double?{
            if(o.isNull(k)){require(nullable){"Missing "+k};return null}
            val v=o.optDouble(k,Double.NaN);require(v.isFinite()&&v in lo..hi){"Invalid "+k};return v
        }
        fun l(o:JSONObject,k:String,lo:Long,hi:Long,nullable:Boolean=false):Long?{
            val v=n(o,k,lo.toDouble(),hi.toDouble(),nullable)?:return null
            require(v==v.toLong().toDouble());return v.toLong()
        }
        val maxTime=3660*86400000L
        val maxWall=System.currentTimeMillis()+86400000L
        fun ContentValues.optional(k:String,v:Long?){if(v==null)putNull(k)else put(k,v)}
        db.beginTransaction()
        try{
            for(i in 0 until items.length()){
                val item=items.getJSONObject(i);val s=item.getJSONObject("session");val points=item.getJSONArray("points")
                pointCount+=points.length();require(pointCount<=100000)
                val id=s.getString("id");require(UUID.fromString(id).toString()==id)
                val begin=l(s,"startWall",0,maxWall)!!;val end=l(s,"endWall",begin,maxWall)!!
                val plugged=l(s,"plugged",0,1)!!
                val on=l(s,"onMs",0,maxTime)!!;val off=l(s,"offMs",0,maxTime-on)!!;val total=on+off
                val sleep=l(s,"sleepMs",0,off)!!
                val pc=l(s,"pctCoverageMs",0,total)!!;val cc=l(s,"chargeCoverageMs",0,total)!!;val pm=l(s,"powerMs",0,total)!!
                if(session(id)!=null)continue
                db.insertOrThrow("sessions",null,ContentValues().apply{
                    put("id",id);put("plugged",plugged);put("startWall",begin);put("endWall",end)
                    optional("startPct",l(s,"startPct",0,100,true));optional("endPct",l(s,"endPct",0,100,true))
                    number("startMah",n(s,"startMah",0.0,30000.0,true));number("endMah",n(s,"endMah",0.0,30000.0,true))
                    put("onMs",on);put("offMs",off);put("sleepMs",sleep);put("pctCoverageMs",pc);put("chargeCoverageMs",cc);put("powerMs",pm)
                    number("onPct",n(s,"onPct",0.0,10000.0));number("offPct",n(s,"offPct",0.0,10000.0));number("chargeMah",n(s,"chargeMah",0.0,30000000.0));number("energyWh",n(s,"energyWh",0.0,300*pm/3600000.0+0.001))
                    number("peakW",n(s,"peakW",0.0,300.0,true));number("tempMax",n(s,"tempMax",-30.0,100.0,true));put("state","imported");putNull("estimate")
                })
                var previous=-1L
                for(j in 0 until points.length()){
                    val p=points.getJSONObject(j);val elapsed=l(p,"elapsed",0,maxTime)!!;require(elapsed>previous);previous=elapsed
                    val wall=l(p,"wall",begin,end)!!;val a=l(p,"onMs",0,total,true);val b=l(p,"offMs",0,total,true);val d=(a?:0)+(b?:0)
                    require((a==null)==(b==null)&&d<=total)
                    db.insertOrThrow("points",null,ContentValues().apply{
                        put("session",id);put("elapsed",elapsed);put("wall",wall);optional("level",l(p,"level",0,100,true));number("watts",n(p,"watts",-300.0,300.0,true));number("temp",n(p,"temp",-30.0,100.0,true));put("screenOn",l(p,"screenOn",0,1)!!)
                        optional("onMs",a);optional("offMs",b);optional("sleepMs",l(p,"sleepMs",0,b?:0,true));number("usedPct",n(p,"usedPct",0.0,100.0,true));number("chargeDelta",n(p,"chargeDelta",0.0,30000.0,true));number("energyWh",n(p,"energyWh",0.0,5.001,true));optional("powerMs",l(p,"powerMs",0,d,true))
                    })
                }
                inserted++
            }
            db.setTransactionSuccessful()
        }finally{db.endTransaction()}
        return inserted
    }
    fun exportRows(id:String,consume:(JSONObject)->Unit){
        readableDatabase.rawQuery("SELECT elapsed,wall,level,watts,temp,screenOn FROM points WHERE session=? ORDER BY seq",arrayOf(id)).use{while(it.moveToNext())consume(row(it))}
    }
}
