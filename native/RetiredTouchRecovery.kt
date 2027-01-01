package com.qtools.originos

import android.content.Context
import android.os.Build
import android.os.Process
import android.util.AtomicFile
import org.json.JSONObject
import java.io.File

/** Read old backups without migrating or applying any settings automatically. */
internal class RetiredTouchRecovery(context:Context){
    private val dir=context.noBackupFilesDir
    private fun file(key:RetiredTouchProfilePolicy.Key)=AtomicFile(File(dir,"touch-engine-v1-"+key.name+".json"))
    private fun exists(file:AtomicFile)=file.baseFile.exists()||File(file.baseFile.path+".bak").exists()||File(file.baseFile.path+".new").exists()
    fun hasBackup()=RetiredTouchProfilePolicy.Key.entries.any{exists(file(it))}
    internal data class Record(val original:String?,val requested:String?,val previous:String?,val pending:Boolean)
    private fun load(key:RetiredTouchProfilePolicy.Key):Record?{
        val backup=file(key)
        if(!exists(backup))return null
        val bytes=backup.readFully()
        require(bytes.size in 1..150000){"Legacy touch backup exceeds limit"}
        val j=JSONObject(String(bytes,Charsets.UTF_8))
        check(j.getInt("version")==1&&j.getInt("user")==Process.myUid()/100000&&DeviceCompatibility.sameDevice(j.getString("fingerprint"),Build.FINGERPRINT)&&j.getString("key")==key.name){"Legacy touch backup belongs to another user or device"}
        fun value(name:String):String?{require(j.has(name));return if(j.isNull(name))null else j.getString(name)}
        val record=Record(value("original"),value("requested"),value("previous"),j.getBoolean("pending"))
        RetiredTouchProfilePolicy.checkedChange(key,record.original,record.requested)
        RetiredTouchProfilePolicy.checkedChange(key,record.previous,record.requested)
        if(key==RetiredTouchProfilePolicy.Key.GAMES){
            RetiredTouchProfilePolicy.preserveOriginalGames(record.original,record.requested)
            RetiredTouchProfilePolicy.preserveOriginalGames(record.original,record.previous)
        }
        return record
    }
    private fun blocked(key:RetiredTouchProfilePolicy.Key,io:IO):Boolean{
        if(!exists(file(key)))return false
        val loaded=runCatching{load(key)}
        if(loaded.isFailure)return true
        val r=loaded.getOrNull()?:return false
        val actual=runCatching{io.read(key)}
        if(actual.isFailure)return false // transient provider error is not a conflict
        val value=actual.getOrNull()
        return value!=r.original&&value!=r.requested&&(!r.pending||value!=r.previous)
    }
    fun canReset(io:IO)=RetiredTouchProfilePolicy.Key.entries.any{blocked(it,io)}
    fun archive(io:IO){
        val targets=RetiredTouchProfilePolicy.Key.entries.filter{blocked(it,io)}
        check(targets.isNotEmpty()){"Restore the previous touch settings instead"}
        for(key in targets)RecoveryArchive.archive(file(key))
    }
    interface IO{
        fun read(key:RetiredTouchProfilePolicy.Key):String?
        fun restore(key:RetiredTouchProfilePolicy.Key,expected:String?,original:String?)
    }
    fun restoreAll(io:IO):Boolean{
        var complete=true
        for(key in RetiredTouchProfilePolicy.Key.entries){
            try{
                val record=load(key)?:continue
                val actual=io.read(key)
                if(actual!=record.original){
                    check(actual==record.requested||(record.pending&&actual==record.previous)){"External change preserved"}
                    io.restore(key,actual,record.original)
                }
                check(io.read(key)==record.original){"Legacy restore readback mismatch"}
                val backup=file(key);backup.delete()
                check(!exists(backup)){"Legacy backup deletion failed"}
            }catch(_:Exception){complete=false}
        }
        return complete
    }
}
