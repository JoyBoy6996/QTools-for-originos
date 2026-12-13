package com.qtools.originos

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.core.content.FileProvider
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.coroutineContext
import org.json.JSONObject

/** Reuses QTools' validated package importer and Android-owned installation confirmation. */
internal object NativeFileInstaller {
    private val containers=setOf("apks","apkm","xapk")
    private fun extension(path:String)=path.substringAfterLast('.', "").lowercase(java.util.Locale.ROOT)
    fun supported(path:String)=extension(path)=="apk"||extension(path) in containers
    fun submit(context:Context,paths:List<String>,cancel:()->Unit):JSONObject {
        require(paths.size in 1..ApkSetValidator.MAX_PARTS)
        val container=paths.size==1&&extension(paths.single()) in containers
        require(container||paths.all{extension(it)=="apk"}){"Select APK files or a single APK container"}
        val root=File(context.cacheDir,"file_manager_exports").apply{mkdirs()}
        val dir=File(root,"install-"+UUID.randomUUID());check(dir.mkdir())
        try{
            val files=if(container){
                val archive=File(dir,"container.zip")
                archive.outputStream().use{out->DaemonFileTransfer.copy(context,paths.single(),out,ApkArchivePolicy.storageLimit(dir,ApkSetValidator.MAX_SET),cancel)}
                val input=ApkSetImporter.unpack(archive,dir,cancel)
                require(input.extras.length()==0){"This container also has OBB files. Extract it and install the APKs separately; OBB is not installed automatically."}
                input.files
            }else{
                var total=0L
                paths.mapIndexed{i,path->
                    cancel()
                    val file=File(dir,"part-$i.apk")
                    val limit=ApkArchivePolicy.storageLimit(dir,minOf(ApkSetValidator.MAX_PART,ApkSetValidator.MAX_SET-total))
                    file.outputStream().use{out->total+=DaemonFileTransfer.copy(context,path,out,limit,cancel)}
                    file
                }
            }
            val verified=ApkSetValidator.inspect(files,cancel)
            val bytes=verified.parts.sumOf{it.file.length()}
            require(dir.usableSpace>bytes+64*ApkArchivePolicy.MIB){"Insufficient storage for Android installer staging"}
            val uris=verified.parts.map{FileProvider.getUriForFile(context,context.packageName+".exports",it.file)}
            cancel()
            return JSONObject(ToolInstaller.install(context,uris))
        }finally{dir.deleteRecursively()}
    }
}

@Composable internal fun FileInstallerDialog(paths:List<String>,onClose:()->Unit){
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    var busy by remember{mutableStateOf(false)}
    var id by remember{mutableStateOf("")}
    var state by remember{mutableStateOf("")}
    var message by remember{mutableStateOf("")}
    val pending=state in setOf("submitted","confirmation")
    LaunchedEffect(id){
        if(id.isEmpty())return@LaunchedEffect
        while(true){
            val record=withContext(Dispatchers.IO){runCatching{JSONObject(ToolInstaller.status(context))}.getOrNull()}
            if(record==null||record.optString("id")!=id){state="failed";message="Installation status unavailable; verify before retrying";break}
            state=record.optString("state");message=record.optString("message")
            if(state !in setOf("submitted","confirmation"))break
            delay(500)
        }
    }
    fun prepare(){
        if(busy||id.isNotEmpty())return
        busy=true;message="Reading and verifying APK files"
        scope.launch{
            try{
                val record=withContext(Dispatchers.IO){
                    val job=coroutineContext
                    NativeFileInstaller.submit(context,paths){job.ensureActive()}
                }
                id=record.getString("id");state=record.getString("state");message=record.optString("message")
            }catch(e:kotlinx.coroutines.CancellationException){throw e}
            catch(e:Exception){state="failed";message=e.message?:"Installation failed"}
            finally{busy=false}
        }
    }
    AppAlertDialog(
        onDismissRequest={if(!busy&&!pending)onClose()},
        title={Text("Install APK")},
        text={
            Column{
                Text(if(paths.size==1)paths.single().substringAfterLast('/') else "${paths.size} APK files")
                Spacer(Modifier.height(8.dp))
                Text(if(message.isBlank())"QTools will validate the files and request Android installation confirmation." else message)
                if(busy||state=="submitted"){Spacer(Modifier.height(8.dp));CircularProgressIndicator()}
            }
        },
        confirmButton={
            PillButton(enabled=!busy&&state!="submitted",onClick={
                when(state){
                    "confirmation"->runCatching{context.startActivity(ToolInstaller.confirmation(context,id))}.onFailure{message=it.message?:"Confirmation unavailable"}
                    "installed","failed"->onClose()
                    else->prepare()
                }
            }){Text(when(state){"confirmation"->"Confirm in Android";"installed","failed"->"Close";"submitted"->"Waiting";else->"Install"})}
        },
        dismissButton={
            if(!busy&&state !in setOf("installed","failed"))PillButtonQuiet(onClick={
                if(pending){
                    busy=true
                    scope.launch{
                        try{withContext(Dispatchers.IO){ToolInstaller.cancel(context,id)};state="failed";message="Installation cancelled"}
                        catch(e:Exception){message=e.message?:"Could not cancel"}
                        finally{busy=false}
                    }
                }else onClose()
            }){Text("Cancel")}
        }
    )
}
