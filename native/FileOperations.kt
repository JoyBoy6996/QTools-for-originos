// Ported from rushiranpise/Shizuku-Next @ acf26ca97515449a6d831fd1ae352090fa12d4a7 (Apache-2.0); adapted for QTools Domain.
package com.qtools.originos

import java.io.File
import java.io.IOException

/**
 * The things done *to* files, as opposed to with them.
 *
 * All of it runs here rather than in the service, which is a decision worth stating: the service
 * hands over descriptors and nothing else, so a copy is one process reading and writing through
 * two of them. That is what makes progress and cancelling possible at all - the app knows how far
 * along it is because it is the one moving the bytes - where a copy implemented in the service
 * would be a blocking call with nothing to report until it finished.
 *
 * Every operation stops at the first thing it cannot do and says which. A half-finished copy or a
 * zip missing its last entry is worse than a failure, because a failure is a thing a person can
 * see and do something about.
 */
object FileOperations {

    /** How much is moved between the two descriptors at a time. */
    private const val Chunk = 64 * 1024

    enum class Stage { COPYING, MOVING, DELETING, COMPRESSING, EXTRACTING, BACKUP, RESTORE }

    /** How far along an operation is, in bytes where bytes are being moved and in files where not. */
    data class Progress(
        val stage: Stage,
        val name: String,
        val done: Long,
        val total: Long
    ) {
        /** 0f..1f, or null where nothing knows the total - a delete, and a walk not yet finished. */
        val fraction: Float? get() = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else null
    }

    sealed interface Outcome {
        data object Done : Outcome
        data class DoneWithMessage(val message:String) : Outcome
        data object Cancelled : Outcome
        data class Failed(val message: String) : Outcome
    }


    // Existing verified, staged Domain jobs instead of app-side descriptor writes.
    suspend fun copy(paths:List<String>,into:String,onProgress:(Progress)->Unit,cancelled:()->Boolean):Outcome =
        submit("copy",Stage.COPYING,paths,into,"",onProgress,cancelled)
    suspend fun move(paths:List<String>,into:String,onProgress:(Progress)->Unit,cancelled:()->Boolean):Outcome =
        submit("move",Stage.MOVING,paths,into,"",onProgress,cancelled)
    suspend fun remove(paths:List<String>,onProgress:(Progress)->Unit,cancelled:()->Boolean={false}):Outcome =
        submit("delete",Stage.DELETING,paths,"","",onProgress,cancelled)
    suspend fun compress(paths:List<String>,target:String,onProgress:(Progress)->Unit,cancelled:()->Boolean):Outcome =
        submit("zip",Stage.COMPRESSING,paths,File(target).parent?:error("Missing destination"),File(target).name,onProgress,cancelled)
    suspend fun extract(archive:String,into:String,onProgress:(Progress)->Unit,cancelled:()->Boolean):Outcome =
        submit("extract",Stage.EXTRACTING,listOf(archive),File(into).parent?:error("Missing destination"),File(into).name,onProgress,cancelled)
    suspend fun backup(pkg:String,dest:String,progress:(Progress)->Unit,cancelled:()->Boolean):Outcome =
        submit("appBackup",Stage.BACKUP,listOf(FileManagerPolicy.INTERNAL),dest,"",progress,cancelled,pkg)
    suspend fun restore(pkg:String,archive:String,progress:(Progress)->Unit,cancelled:()->Boolean):Outcome =
        submit("appRestore",Stage.RESTORE,listOf(archive),"","",progress,cancelled,pkg)
    private suspend fun submit(kind:String,stage:Stage,paths:List<String>,dest:String,name:String,progress:(Progress)->Unit,cancelled:()->Boolean,pkg:String=""):Outcome {
        var id:String?=null
        var terminal=false
        try{
            if(cancelled())return Outcome.Cancelled
            val args=org.json.JSONObject().put("kind",kind).put("sources",org.json.JSONArray(paths)).put("dest",dest)
                .put("archiveName",name).put("packageName",pkg).put("consent",kind in setOf("delete","move","appBackup","appRestore"))
            val job=PrivilegedFiles.call("file.enqueue",args);id=job.getString("id")
            var cancelSent=false
            while(true){
                if(cancelled()&&!cancelSent){
                    PrivilegedFiles.call("file.control",org.json.JSONObject().put("id",id).put("action","cancel"))
                    cancelSent=true
                }
                val jobs=PrivilegedFiles.jobs()
                val state=(0 until jobs.length()).map{jobs.getJSONObject(it)}.firstOrNull{it.getString("id")==id}
                    ?:return Outcome.Failed("Transfer status unavailable; refresh before retrying")
                progress(Progress(stage,state.optString("message").ifBlank{paths.firstOrNull()?.substringAfterLast('/').orEmpty()},state.optLong("bytes"),state.optLong("total")))
                when(state.getString("state")){
                    "completed"->{terminal=true;return if(kind in setOf("appBackup","appRestore"))Outcome.DoneWithMessage(state.optString("message")) else Outcome.Done}
                    "cancelled"->{terminal=true;return if(state.optString("message").contains("rollback",true))Outcome.Failed(state.optString("message")) else Outcome.Cancelled}
                    "failed"->{terminal=true;return Outcome.Failed(state.optString("message","Operation failed"))}
                }
                kotlinx.coroutines.delay(500L)
            }
        }catch(e:kotlinx.coroutines.CancellationException){throw e}
        catch(e:Exception){return Outcome.Failed(e.message?:"Operation failed")}
        finally{if(id!=null&&!terminal)runCatching{PrivilegedFiles.call("file.control",org.json.JSONObject().put("id",id).put("action","cancel"))}}
    }
}
