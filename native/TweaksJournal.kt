package com.qtools.originos

import android.content.Context
import android.os.Build
import android.os.Process
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileNotFoundException

/** Private, non-backed-up journal. Original values remain until verified restoration. */
internal class TweaksJournal(context:Context,private val feature:String):TweaksTransaction.Journal {
    private val keys=TweaksPolicy.recoveryKeys(feature)
    private val user=Process.myUid()/100000
    private val file=AtomicFile(File(context.noBackupFilesDir,"system-tweak-v1-"+feature+".json"))
    private fun value(j:JSONObject,k:String):String?{require(j.has(k));return if(j.isNull(k))null else j.getString(k)}
    override fun load():TweaksTransaction.Record? {
        val bytes=try{file.readFully()}catch(_:FileNotFoundException){
            check(!file.baseFile.exists()&&!File(file.baseFile.path+".bak").exists()&&!File(file.baseFile.path+".new").exists()){"Backup unreadable"}
            return null
        }
        require(bytes.size in 1..65536)
        val j=JSONObject(String(bytes,Charsets.UTF_8))
        check(j.getInt("version")==1&&j.getInt("user")==user&&DeviceCompatibility.sameDevice(j.getString("fingerprint"),Build.FINGERPRINT)&&j.getString("feature")==feature){"Backup belongs to another user or device; recovery required"}
        val rows=j.getJSONArray("entries")
        require(rows.length() in 1..keys.size)
        val entries=(0 until rows.length()).map{i->
            val row=rows.getJSONObject(i);val key=TweaksPolicy.Key.valueOf(row.getString("key"))
            require(key in keys)
            val original=value(row,"original");val requested=value(row,"requested");val previous=value(row,"previous")
            require(listOf(original,requested,previous).all{TweaksPolicy.baseline(key,it)})
            TweaksTransaction.Entry(key,original,requested,previous)
        }
        require(entries.map{it.key}.distinct().size==entries.size)
        return TweaksTransaction.Record(entries,j.getBoolean("pending"))
    }
    override fun save(record:TweaksTransaction.Record){
        val j=JSONObject().put("version",1).put("user",user).put("fingerprint",Build.FINGERPRINT).put("feature",feature).put("pending",record.pending)
            .put("entries",JSONArray(record.entries.map{e->JSONObject().put("key",e.key.name).put("original",e.original?:JSONObject.NULL).put("requested",e.requested?:JSONObject.NULL).put("previous",e.previous?:JSONObject.NULL)}))
        val out=file.startWrite()
        try{out.write(j.toString().toByteArray(Charsets.UTF_8));file.finishWrite(out)}
        catch(e:Exception){file.failWrite(out);throw e}
        check(load()==record){"Backup verification failed"}
    }
    fun archive(){RecoveryArchive.archive(file)}
    override fun clear(){file.delete();check(load()==null){"Backup deletion failed"}}
}
