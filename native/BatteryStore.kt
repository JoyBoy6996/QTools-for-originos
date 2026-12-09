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
internal class BatteryStore(context:Context):SQLiteOpenHelper(context,"battery_history.db",null,1) {
    override fun onConfigure(db:SQLiteDatabase){db.setForeignKeyConstraintsEnabled(true)}
    override fun onCreate(db:SQLiteDatabase){
        db.execSQL("CREATE TABLE sessions(id TEXT PRIMARY KEY,plugged INTEGER NOT NULL,startWall INTEGER NOT NULL,endWall INTEGER NOT NULL,startPct INTEGER,endPct INTEGER,startMah REAL,endMah REAL,onMs INTEGER NOT NULL DEFAULT 0,offMs INTEGER NOT NULL DEFAULT 0,sleepMs INTEGER NOT NULL DEFAULT 0,onPct REAL NOT NULL DEFAULT 0,offPct REAL NOT NULL DEFAULT 0,pctCoverageMs INTEGER NOT NULL DEFAULT 0,chargeMah REAL NOT NULL DEFAULT 0,chargeCoverageMs INTEGER NOT NULL DEFAULT 0,energyWh REAL NOT NULL DEFAULT 0,powerMs INTEGER NOT NULL DEFAULT 0,peakW REAL,tempMax REAL,state TEXT NOT NULL,estimate REAL)")
        db.execSQL("CREATE TABLE points(seq INTEGER PRIMARY KEY AUTOINCREMENT,session TEXT NOT NULL REFERENCES sessions(id) ON DELETE CASCADE,elapsed INTEGER NOT NULL,wall INTEGER NOT NULL,level INTEGER,watts REAL,temp REAL,screenOn INTEGER NOT NULL)")
        db.execSQL("CREATE INDEX battery_points_session ON points(session,seq)")
        db.execSQL("CREATE INDEX battery_session_wall ON sessions(startWall)")
    }
    override fun onUpgrade(db:SQLiteDatabase,oldVersion:Int,newVersion:Int){error("Unsupported battery history migration")}
    fun recover(){writableDatabase.execSQL("UPDATE sessions SET state='interrupted' WHERE state='active'")}
    private fun ContentValues.number(key:String,value:Double?){if(value==null)putNull(key)else put(key,value)}
    private fun ContentValues.level(key:String,value:Int?){if(value==null)putNull(key)else put(key,value)}
    private fun append(db:SQLiteDatabase,id:String,s:BatteryMath.Sample,elapsed:Long){
        db.insertOrThrow("points",null,ContentValues().apply{
            put("session",id);put("elapsed",elapsed);put("wall",s.wall);level("level",s.level);number("watts",s.watts);number("temp",s.temp);put("screenOn",if(s.on)1 else 0)
        })
    }
    fun begin(s:BatteryMath.Sample):String{
        val id=UUID.randomUUID().toString();val db=writableDatabase
        db.beginTransaction()
        try{
            db.insertOrThrow("sessions",null,ContentValues().apply{
                put("id",id);put("plugged",if(s.plugged)1 else 0);put("startWall",s.wall);put("endWall",s.wall);level("startPct",s.level);level("endPct",s.level);number("startMah",s.chargeMah);number("endMah",s.chargeMah);number("peakW",s.watts?.let{kotlin.math.abs(it)});number("tempMax",s.temp);put("state","active")
            })
            append(db,id,s,0);db.setTransactionSuccessful()
        }finally{db.endTransaction()}
        return id
    }
    fun advance(id:String,s:BatteryMath.Sample,d:BatteryMath.Delta,elapsed:Long){
        val db=writableDatabase;db.beginTransaction()
        try{
            db.execSQL("UPDATE sessions SET endWall=?,endPct=?,endMah=?,onMs=onMs+?,offMs=offMs+?,sleepMs=sleepMs+?,onPct=onPct+?,offPct=offPct+?,pctCoverageMs=pctCoverageMs+?,chargeMah=chargeMah+?,chargeCoverageMs=chargeCoverageMs+?,energyWh=energyWh+?,powerMs=powerMs+?,peakW=CASE WHEN ? IS NULL THEN peakW WHEN peakW IS NULL THEN ? ELSE MAX(peakW,?) END,tempMax=CASE WHEN ? IS NULL THEN tempMax WHEN tempMax IS NULL THEN ? ELSE MAX(tempMax,?) END WHERE id=? AND state='active'",
                arrayOf<Any?>(s.wall,s.level,s.chargeMah,d.onMs,d.offMs,d.sleepMs,if(d.onMs>0)d.usedPct?:0.0 else 0.0,if(d.offMs>0)d.usedPct?:0.0 else 0.0,if(d.usedPct!=null)d.duration else 0L,d.dischargeMah?:0.0,if(d.dischargeMah!=null)d.duration else 0L,d.energyWh?:0.0,d.powerMs,s.watts?.let{kotlin.math.abs(it)},s.watts?.let{kotlin.math.abs(it)},s.watts?.let{kotlin.math.abs(it)},s.temp,s.temp,s.temp,id))
            append(db,id,s,elapsed);db.setTransactionSuccessful()
        }finally{db.endTransaction()}
    }
    fun finish(id:String,complete:Boolean){
        val db=writableDatabase
        db.beginTransaction()
        try{
            val row=session(id)
            val estimate=if(complete&&row?.optInt("plugged")==1)BatteryMath.capacity(
                row.optInt("startPct",-1).takeIf{it>=0},row.optInt("endPct",-1).takeIf{it>=0},
                row.optDouble("startMah",Double.NaN).takeIf{it.isFinite()},row.optDouble("endMah",Double.NaN).takeIf{it.isFinite()}
            )else null
            db.update("sessions",ContentValues().apply{put("state",if(complete)"completed"else "interrupted");number("estimate",estimate)},"id=? AND state='active'",arrayOf(id))
            db.setTransactionSuccessful()
        }finally{db.endTransaction()}
    }
    private fun row(c:Cursor):JSONObject{
        val out=JSONObject()
        for(i in 0 until c.columnCount)out.put(c.getColumnName(i),when(c.getType(i)){Cursor.FIELD_TYPE_NULL->JSONObject.NULL;Cursor.FIELD_TYPE_INTEGER->c.getLong(i);Cursor.FIELD_TYPE_FLOAT->c.getDouble(i);else->c.getString(i)})
        return out
    }
    fun session(id:String):JSONObject?=readableDatabase.rawQuery("SELECT * FROM sessions WHERE id=?",arrayOf(id)).use{if(it.moveToFirst())row(it)else null}
    fun history(plugged:Boolean,selected:String?):JSONObject{
        val db=readableDatabase;val a=JSONArray()
        db.rawQuery("SELECT * FROM sessions WHERE plugged=? ORDER BY startWall DESC LIMIT 60",arrayOf(if(plugged)"1"else "0")).use{while(it.moveToNext())a.put(row(it))}
        val item=if(selected!=null)session(selected)?.takeIf{it.optInt("plugged")==if(plugged)1 else 0}else a.optJSONObject(0)
        val points=JSONArray()
        if(item!=null)db.rawQuery("SELECT * FROM (SELECT elapsed,wall,level,watts,temp,screenOn FROM points WHERE session=? ORDER BY seq DESC LIMIT 500) ORDER BY elapsed",arrayOf(item.getString("id"))).use{while(it.moveToNext())points.put(row(it))}
        return JSONObject().put("sessions",a).put("selected",item?:JSONObject.NULL).put("points",points).put("pointLimit",500)
    }
    fun estimates():JSONArray{
        val a=JSONArray()
        readableDatabase.rawQuery("SELECT startWall,estimate FROM sessions WHERE estimate IS NOT NULL AND state='completed' ORDER BY startWall DESC LIMIT 60",null).use{while(it.moveToNext())a.put(row(it))}
        return a
    }
    fun prune(days:Int){
        val db=writableDatabase
        if(days>0)db.delete("sessions","state!='active' AND endWall<?",arrayOf((System.currentTimeMillis()-days*86400000L).toString()))
        // Bound completed history even with retention set to unlimited.
        db.execSQL("DELETE FROM sessions WHERE state!='active' AND id IN (SELECT id FROM sessions WHERE state!='active' ORDER BY startWall DESC LIMIT -1 OFFSET 2000)")
    }
    fun clear(){writableDatabase.delete("sessions",null,null)}
    fun exportRows(id:String,consume:(JSONObject)->Unit){
        readableDatabase.rawQuery("SELECT elapsed,wall,level,watts,temp,screenOn FROM points WHERE session=? ORDER BY seq",arrayOf(id)).use{while(it.moveToNext())consume(row(it))}
    }
}
