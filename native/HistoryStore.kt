package com.qtools.originos

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONArray
import org.json.JSONObject

internal class HistoryStore(context: Context) : SQLiteOpenHelper(context, "qtools_history.db", null, 2) {
    private var recovered = false
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE sessions (id TEXT PRIMARY KEY, package_name TEXT NOT NULL, started_at INTEGER NOT NULL, updated_at INTEGER NOT NULL, status TEXT NOT NULL, payload TEXT NOT NULL)")
        db.execSQL("CREATE INDEX sessions_recent ON sessions(updated_at DESC)")
        createDetailTable(db)
    }
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        check(oldVersion==1&&newVersion==2){"Unsupported history migration"}
        createDetailTable(db)
    }
    private fun createDetailTable(db:SQLiteDatabase){
        db.execSQL("CREATE TABLE recording_detail (session_id TEXT NOT NULL, from_index INTEGER NOT NULL, until_index INTEGER NOT NULL, payload TEXT NOT NULL, PRIMARY KEY(session_id,from_index))")
    }
    fun detailThrough(id:String):Int {
        ready().rawQuery("SELECT COALESCE(MAX(until_index),0) FROM recording_detail WHERE session_id=?",arrayOf(id)).use { c->c.moveToFirst();return c.getInt(0) }
    }
    private fun ready(): SQLiteDatabase {
        val db = writableDatabase
        if (!recovered) {
            db.execSQL("UPDATE sessions SET status='interrupted' WHERE status='recording'")
            recovered = true
        }
        return db
    }
    fun save(entry: HistoryEntry) {
        val payload = JSONObject(entry.sample.summary)
        // Do not persist live FPS as though it were a current measurement.
        payload.put("fps", JSONObject.NULL)
        payload.put("points", JSONArray(entry.points.map {
            JSONObject().put("ms", it.ms).put("fps", it.fps)
        }))
        val values = ContentValues().apply {
            put("id", entry.id); put("package_name", entry.pkg); put("started_at", entry.startedAt)
            put("updated_at", entry.updatedAt); put("status", entry.status); put("payload", payload.toString())
        }
        check(ready().insertWithOnConflict("sessions", null, values, SQLiteDatabase.CONFLICT_REPLACE) != -1L) {
            "Unable to save history"
        }
    }
    fun saveRecording(payload: JSONObject, status: String, pages:List<JSONObject> = emptyList()) {
        val values = ContentValues().apply {
            put("id", payload.getString("id"))
            put("package_name", payload.getString("packageName"))
            put("started_at", payload.getLong("startedAt"))
            put("updated_at", payload.getLong("updatedAt"))
            put("status", status)
            put("payload", payload.toString())
        }
        val db=ready()
        db.beginTransaction()
        try{
            for(page in pages){
                val data=ContentValues().apply{
                    put("session_id",payload.getString("id"));put("from_index",page.getInt("from"))
                    put("until_index",page.getInt("until"));put("payload",page.getJSONArray("points").toString())
                }
                check(db.insertWithOnConflict("recording_detail",null,data,SQLiteDatabase.CONFLICT_REPLACE)!=-1L){"Unable to save recording detail"}
            }
            check(db.insertWithOnConflict("sessions", null, values, SQLiteDatabase.CONFLICT_REPLACE) != -1L) {"Unable to save recording"}
            db.setTransactionSuccessful()
        }finally{db.endTransaction()}
    }

    fun list(offset: Int): String {
        val out = JSONArray()
        ready().query("sessions", arrayOf("id","package_name","started_at","updated_at","status","payload"),
            "status != ?", arrayOf("recording"), null, null, "updated_at DESC, id DESC",
            offset.coerceIn(0, 1000000).toString() + ",50").use { cursor ->
            while (cursor.moveToNext()) {
                val item = JSONObject(cursor.getString(5))
                item.remove("points"); item.remove("frameTimes"); item.remove("telemetry"); item.remove("appStats"); item.remove("frameStatistics")
                out.put(item.put("id", cursor.getString(0)).put("packageName", cursor.getString(1))
                    .put("startedAt",cursor.getLong(2)).put("updatedAt",cursor.getLong(3)).put("historyStatus",cursor.getString(4)).put("active",false))
            }
        }
        return out.toString()
    }
    private fun baseDetail(id: String): String {
        ready().query("sessions", arrayOf("id","package_name","started_at","updated_at","status","payload"),
            "id = ? AND status != ?", arrayOf(id,"recording"), null,null,null,"1").use { c ->
            check(c.moveToFirst()) { "Session not found" }
            return JSONObject(c.getString(5)).put("id",c.getString(0)).put("packageName",c.getString(1))
                .put("startedAt",c.getLong(2)).put("updatedAt",c.getLong(3)).put("historyStatus",c.getString(4)).put("active",false).toString()
        }
    }
    fun detail(id:String):String{
        val item=JSONObject(baseDetail(id))
        if(item.optInt("detailVersion") in 1..2){
            val end=item.optInt("detailThrough").coerceIn(0,RecordingTimeline.detailLimit(item.optInt("detailVersion")))
            val points=JSONArray();var cursor=0
            ready().query("recording_detail",arrayOf("from_index","until_index","payload"),"session_id = ?",arrayOf(id),null,null,"from_index ASC").use { c->
                while(c.moveToNext()){
                    val from=c.getInt(0);val until=c.getInt(1)
                    if(from!=cursor||until<=from||until>end)break
                    val chunk=JSONArray(c.getString(2))
                    for(i in 0 until chunk.length())points.put(chunk.getJSONArray(i))
                    cursor=until
                }
            }
            item.put("detailStoredThrough",cursor).put("fpsDetail",points)
        }
        return item.toString()
    }
    fun saveNote(id:String,note:String) {
        val db=ready()
        val item=JSONObject(baseDetail(id)).put("note",note)
        val values=ContentValues().apply { put("payload",item.toString()) }
        check(db.update("sessions",values,"id = ? AND status != ?",arrayOf(id,"recording"))==1) { "Session not found" }
    }
    fun isCompleted(id:String):Boolean {
        ready().query("sessions",arrayOf("status"),"id = ?",arrayOf(id),null,null,null,"1").use{c->return c.moveToFirst()&&c.getString(0)=="completed"}
    }
    fun rename(id:String,name:String){
        val db=ready()
        val item=JSONObject(baseDetail(id))
        if(name.isBlank())item.remove("customName") else item.put("customName",name)
        val values=ContentValues().apply{put("payload",item.toString())}
        check(db.update("sessions",values,"id = ? AND status != ?",arrayOf(id,"recording"))==1){"Session not found"}
    }
    fun delete(id: String) {
        val db=ready();db.beginTransaction()
        try{
            check(db.delete("sessions","id = ? AND status != ?",arrayOf(id,"recording")) == 1) { "Session not found" }
            db.delete("recording_detail","session_id = ?",arrayOf(id))
            db.setTransactionSuccessful()
        }finally{db.endTransaction()}
    }
}
