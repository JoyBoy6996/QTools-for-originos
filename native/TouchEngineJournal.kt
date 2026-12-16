package com.qtools.originos

import android.content.Context
import android.os.Build
import android.os.Process
import android.util.AtomicFile
import org.json.JSONObject
import java.io.File
import java.io.FileNotFoundException

internal class TouchEngineJournal(context:Context,private val key:TouchEnginePolicy.Key):TouchEngineTransaction.Store{
    private val file=AtomicFile(File(context.noBackupFilesDir,"touch-engine-v1-"+key.name+".json"))
    private fun value(j:JSONObject,k:String):String?{require(j.has(k));return if(j.isNull(k))null else j.getString(k)}
    override fun load():TouchEngineTransaction.Record?{
        val bytes=try{file.readFully()}catch(_:FileNotFoundException){
            check(!file.baseFile.exists()&&!File(file.baseFile.path+".bak").exists()){"Touch backup unreadable"}
            return null
        }
        require(bytes.size in 1..150000)
        val j=JSONObject(String(bytes,Charsets.UTF_8))
        check(j.getInt("version")==1&&j.getInt("user")==Process.myUid()/100000&&j.getString("fingerprint")==Build.FINGERPRINT&&j.getString("key")==key.name){"Backup belongs to another user or firmware"}
        val original=value(j,"original");val requested=value(j,"requested");val previous=value(j,"previous")
        TouchEnginePolicy.checkedChange(key,original,requested)
        TouchEnginePolicy.checkedChange(key,previous,requested)
        if(key==TouchEnginePolicy.Key.GAMES){
            TouchEnginePolicy.preserveOriginalGames(original,requested)
            TouchEnginePolicy.preserveOriginalGames(original,previous)
        }
        return TouchEngineTransaction.Record(original,requested,previous,j.getBoolean("pending"))
    }
    override fun save(record:TouchEngineTransaction.Record){
        val j=JSONObject().put("version",1).put("key",key.name).put("user",Process.myUid()/100000).put("fingerprint",Build.FINGERPRINT)
            .put("original",record.original?:JSONObject.NULL).put("requested",record.requested?:JSONObject.NULL)
            .put("previous",record.previous?:JSONObject.NULL).put("pending",record.pending)
        val out=file.startWrite()
        try{out.write(j.toString().toByteArray(Charsets.UTF_8));file.finishWrite(out)}
        catch(e:Exception){file.failWrite(out);throw e}
        check(load()==record){"Touch backup verification failed"}
    }
    override fun clear(){file.delete();check(load()==null){"Touch backup deletion failed"}}
}
