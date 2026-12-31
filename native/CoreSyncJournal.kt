package com.qtools.originos

import android.os.Process
import android.system.Os
import android.system.OsConstants
import android.system.ErrnoException
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileNotFoundException
import java.nio.channels.FileChannel
import java.nio.channels.FileLock
import java.nio.file.LinkOption
import java.nio.file.Files
import java.nio.file.StandardOpenOption

/** Single durable transaction shared by Domain and Shizuku; shell/root are
 * trusted peers, never app-controlled paths or handle arguments. */
internal class CoreSyncJournal(private val owner:Int):AutoCloseable {
    private val dir=File("/data/local/tmp/qtools-coresync-v1")
    private val path=File(dir,"sessions.json")
    private val file=AtomicFile(path)
    private val lockPath=File(dir,"sessions.lock")
    private val channel:FileChannel
    private val lock:FileLock
    init{
        check(Process.myUid()==2000&&owner in 10000..99999){"Owner shell required"}
        try{Os.mkdir(dir.path,448)}catch(e:ErrnoException){if(e.errno!=OsConstants.EEXIST)throw e}
        val stat=Os.lstat(dir.path)
        check(OsConstants.S_ISDIR(stat.st_mode)&&stat.st_uid==2000&&(stat.st_mode and 511)==448){"Unsafe CoreSync directory"}
        validate(lockPath)
        channel=FileChannel.open(lockPath.toPath(),StandardOpenOption.CREATE,StandardOpenOption.WRITE,LinkOption.NOFOLLOW_LINKS)
        try{
            validate(lockPath);Os.chmod(lockPath.path,384)
            lock=channel.tryLock()?:error("CoreSync operation already running")
        }catch(e:Exception){channel.close();throw e}
    }
    private fun validate(f:File){
        try{
            val s=Os.lstat(f.path)
            check(OsConstants.S_ISREG(s.st_mode)&&s.st_uid==2000&&s.st_nlink==1L){"Unsafe CoreSync journal file"}
        }catch(e:ErrnoException){if(e.errno!=OsConstants.ENOENT)throw e}
    }
    private fun validateFiles(){
        check(lock.isValid)
        listOf(path,File(path.path+".bak"),File(path.path+".new")).forEach(::validate)
    }
    private fun emptyJournal()=JSONObject().put("version",2).put("owner",owner)
        .put("history",JSONArray()).put("session",JSONObject.NULL)
    private fun recordBoot(j:JSONObject,key:String):String?{
        val record=j.opt(key)
        if(record==null||record==JSONObject.NULL)return null
        require(record is JSONObject){"Invalid CoreSync journal record"}
        return record.getString("boot")
    }
    private fun resetForeignJournal(j:JSONObject):JSONObject{
        // Only the current installed owner can replace a foreign journal.
        check(DaemonContinuity.installed().uid==owner){"Reconnect QTools access for the current installation"}
        require(j.has("session")){"Invalid CoreSync journal"}
        val boot=File("/proc/sys/kernel/random/boot_id").readText().trim()
        check(CoreSyncPolicy.canResetForeignJournal(boot,recordBoot(j,"session"),recordBoot(j,"probe"))){
            "Previous CoreSync request may still be active; restart device to reset"
        }
        // Atomically discard old history, handles and compatibility data.
        // Keep the shared lock inode; never release a previous owner's handle.
        val fresh=emptyJournal()
        save(fresh)
        return fresh
    }
    fun load():JSONObject{
        validateFiles()
        val bytes=try{file.openRead().use{input->
            val out=java.io.ByteArrayOutputStream()
            val buf=ByteArray(4096)
            while(true){val n=input.read(buf);if(n<0)break;require(out.size()+n<=262144){"CoreSync journal too large"};out.write(buf,0,n)}
            out.toByteArray()
        }}catch(_:FileNotFoundException){
            check(listOf(path,File(path.path+".bak"),File(path.path+".new")).none{Files.exists(it.toPath(),LinkOption.NOFOLLOW_LINKS)}){"CoreSync journal unreadable"}
            return emptyJournal()
        }
        val j=JSONObject(bytes.toString(Charsets.UTF_8))
        check(j.getInt("version") in 1..2){"Unsupported CoreSync journal version"}
        val previousOwner=j.getInt("owner")
        check(previousOwner in 10000..99999){"Invalid CoreSync journal owner"}
        if(previousOwner!=owner)return resetForeignJournal(j)
        require(j.has("session"));require(j.getJSONArray("history").length()<=CoreSyncPolicy.MAX_HISTORY)
        j.optJSONObject("session")?.let(::validateSession)
        j.optJSONObject("probe")?.let{probe->
            require(j.isNull("session")&&probe.getString("boot").matches(Regex("[0-9a-f-]{36}")))
            require(probe.getString("identity").matches(Regex("[0-9]+:[0-9]+"))&&probe.getLong("startedAt")>0)
            if(probe.has("handle"))require(probe.getInt("handle")>0)
        }
        j.optJSONObject("compatibility")?.let{c->
            require(c.getString("fingerprint").length in 1..200&&c.getString("identity").matches(Regex("[0-9]+:[0-9]+")))
            require(c.getString("boot").matches(Regex("[0-9a-f-]{36}")))
            require(c.getString("config").matches(Regex("[0-9a-f]{64}"))&&c.getLong("testedAt")>0)
            val ids=c.getJSONArray("resourceIds").let{a->List(a.length()){a.getString(it)}}
            require(ids.size<=9)
            if(ids.isNotEmpty())CoreSyncPolicy.resolveRecord(c.optString("deviceId").takeIf{it.isNotBlank()},c.getString("fingerprint"),ids)
        }
        return j
    }
    private fun validateSession(s:JSONObject){
        require(s.getString("id").matches(Regex("[0-9a-f-]{36}")))
        require(s.getString("boot").matches(Regex("[0-9a-f-]{36}")))
        require(s.getString("identity").matches(Regex("[0-9]+:[0-9]+")))
        require(s.getString("fingerprint").length in 1..200)
        require(s.getString("provider") in setOf("Domain","Shizuku"))
        require(s.getString("state") in setOf("pending","active","stopping","unknown","verifying"))
        CoreSyncPolicy.Profile.valueOf(s.getString("profile"))
        val duration=CoreSyncPolicy.durationMs(s.getInt("minutes"))
        val elapsed=s.getLong("startElapsed");val uptime=s.getLong("startUptime");val deadline=s.getLong("deadlineUptime")
        require(elapsed>=0&&uptime>=0&&deadline>=uptime+duration&&deadline<=uptime+duration+120_000)
        require(s.getLong("startedAt")>0)
        val ids=s.optJSONArray("resourceIds")?.let{a->List(a.length()){a.getString(it)}}?:CoreSyncPolicy.resources.map{it.path}
        val map=CoreSyncPolicy.resolveRecord(s.optString("deviceId").takeIf{it.isNotBlank()},s.getString("fingerprint"),ids)
        for(key in listOf("before","targets")){
            val arr=s.getJSONArray(key);require(arr.length()==map.size)
            for(i in 0 until arr.length())require(arr.getInt(i) in 1..10_000_000)
        }
        require(s.has("handle"))
        if(!s.isNull("handle"))require(s.getInt("handle")>0)
        if(s.getString("state")=="active")require(!s.isNull("handle"))
    }
    fun save(j:JSONObject){
        validateFiles()
        j.optJSONObject("session")?.let(::validateSession)
        // A downgraded provider must fail closed rather than ignore a v2 probe.
        j.put("version",2)
        val bytes=j.toString().toByteArray(Charsets.UTF_8)
        require(bytes.size<=262144)
        val out=file.startWrite()
        try{out.write(bytes);file.finishWrite(out)}
        catch(e:Exception){file.failWrite(out);throw e}
        Os.chmod(path.path,384)
        check(load().toString()==j.toString()){"CoreSync journal write not verified"}
    }
    override fun close(){try{lock.release()}finally{channel.close()}}
}
