package com.qtools.originos

import android.os.Process
import android.system.Os
import android.system.OsConstants
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileNotFoundException
import java.nio.channels.FileChannel
import java.nio.channels.FileLock
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardOpenOption

/** Shared across the two shell providers, private to the authorized shell UID.
 * A lock is held for the entire controller session, including recovery.
 * No caller-controlled paths; other processes with shell/root UID are trusted peers.
 */
internal class FrameEngineJournal(private val owner:Int):FrameEngineTransaction.Journal,AutoCloseable {
    private val dir=File("/data/local/tmp/qtools-frame-engine-v1")
    private val path=File(dir,"journal.json")
    private val file=AtomicFile(path)
    private val lockPath=File(dir,"controller.lock")
    private val channel:FileChannel
    private val lock:FileLock
    init{
        check(Process.myUid()==2000&&owner in 10000..99999){"Owner shell required"}
        try{Os.mkdir(dir.path,448)}catch(e:android.system.ErrnoException){if(e.errno!=OsConstants.EEXIST)throw e}
        val stat=Os.lstat(dir.path)
        check(OsConstants.S_ISDIR(stat.st_mode)&&stat.st_uid==2000&&(stat.st_mode and 511)==448){"Unsafe Frame Engine journal directory"}
        validateFile(lockPath)
        channel=FileChannel.open(lockPath.toPath(),StandardOpenOption.CREATE,StandardOpenOption.WRITE,LinkOption.NOFOLLOW_LINKS)
        try{
            validateFile(lockPath);Os.chmod(lockPath.path,384)
            lock=channel.tryLock()?:error("Another Frame Engine provider is still active")
        }catch(e:Exception){channel.close();throw e}
    }
    private fun validateFile(f:File){
        try{
            val s=Os.lstat(f.path)
            check(OsConstants.S_ISREG(s.st_mode)&&s.st_uid==2000&&s.st_nlink==1L){"Unsafe Frame Engine journal file"}
        }catch(e:android.system.ErrnoException){if(e.errno!=OsConstants.ENOENT)throw e}
    }
    private fun validateFiles(){
        check(lock.isValid)
        for(f in listOf(path,File(path.path+".bak"),File(path.path+".new")))validateFile(f)
    }
    override fun load():FrameEngineTransaction.Snapshot?{
        validateFiles()
        val bytes=try{file.openRead().use{input->
            val out=java.io.ByteArrayOutputStream();val buffer=ByteArray(1024)
            while(true){val n=input.read(buffer);if(n<0)break;require(out.size()+n<=8192){"Journal too large"};out.write(buffer,0,n)}
            out.toByteArray()
        }}catch(_:FileNotFoundException){
            // Do not turn permission/corruption errors into an absent record.
            check(!Files.exists(path.toPath(),LinkOption.NOFOLLOW_LINKS)&&
                !Files.exists(File(path.path+".bak").toPath(),LinkOption.NOFOLLOW_LINKS)){"Journal unreadable"}
            return null
        }
        require(bytes.size in 1..8192){"Invalid journal size"}
        val j=JSONObject(bytes.toString(Charsets.UTF_8))
        check(j.getInt("version")==1){"Unknown Frame Engine journal version"}
        // This journal is owned by shell, not the app UID. After reinstall,
        // accept the old UID only for the currently installed QTools owner.
        // Keep all path/lock/entry validation and compare-before-restore intact.
        check(FrameEngineJournalOwner.accepts(j.getInt("owner"),owner){
            DaemonContinuity.installed().uid
        }){"Frame Engine journal owner mismatch"}
        val a=j.getJSONArray("entries");require(a.length() in 1..4)
        val entries=(0 until a.length()).map{i->
            val v=a.getJSONObject(i)
            val key=FrameEnginePolicy.Key.valueOf(v.getString("key"))
            val before=if(v.isNull("before"))null else v.getString("before")
            val req=v.getString("requested")
            require(FrameEnginePolicy.inactive(key,before)&&FrameEnginePolicy.validJournalRequest(key,req)){"Invalid journal entry"}
            FrameEngineTransaction.Entry(key,before,req)
        }
        require(entries.map{it.key}.distinct().size==entries.size)
        return FrameEngineTransaction.Snapshot(entries)
    }
    override fun save(snapshot:FrameEngineTransaction.Snapshot){
        validateFiles()
        val j=JSONObject().put("version",1).put("owner",owner).put("entries",JSONArray(snapshot.entries.map{e->
            JSONObject().put("key",e.key.name).put("before",e.before?:JSONObject.NULL).put("requested",e.requested)
        }))
        val out=file.startWrite()
        try{out.write(j.toString().toByteArray(Charsets.UTF_8));file.finishWrite(out)}
        catch(e:Exception){file.failWrite(out);throw e}
        Os.chmod(path.path,384)
        check(load()==snapshot){"Journal not durable"}
    }
    override fun clear(){
        validateFiles();file.delete()
        check(load()==null){"Journal cleanup not confirmed"}
    }
    override fun close(){try{lock.release()}finally{channel.close()}}
}
