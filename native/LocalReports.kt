package com.qtools.originos

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/** Storage Access Framework only: no all-files permission, no raw shared-storage paths. */
internal object LocalReports {
    private const val AUTH="com.android.externalstorage.documents"
    private const val KEY="report_tree"
    fun mime(format:String)=when(format){"pdf"->"application/pdf";"png"->"image/png";"csv"->"text/csv";"json"->"application/json";else->error("Unsupported report format")}
    fun validTree(uri:Uri):Boolean=try {
        uri.scheme=="content" && !uri.authority.isNullOrBlank() && DocumentsContract.isTreeUri(uri) &&
            ReportFolderPolicy.allowed(uri.authority.orEmpty(),DocumentsContract.getTreeDocumentId(uri))
    }catch(_:Exception){false}
    private fun prefs(c:Context)=c.getSharedPreferences("qtools_ui",Context.MODE_PRIVATE)
    private fun stored(c:Context)=prefs(c).getString(KEY,null)?.let(Uri::parse)
    private fun hasGrant(c:Context,uri:Uri)=c.contentResolver.persistedUriPermissions.any{it.uri==uri&&it.isReadPermission&&it.isWritePermission}
    private fun writable(c:Context,uri:Uri):Boolean=runCatching{
        val doc=DocumentsContract.buildDocumentUriUsingTree(uri,DocumentsContract.getTreeDocumentId(uri))
        c.contentResolver.query(doc,arrayOf(DocumentsContract.Document.COLUMN_MIME_TYPE,DocumentsContract.Document.COLUMN_FLAGS),null,null,null)?.use{
            it.moveToFirst()&&it.getString(0)==DocumentsContract.Document.MIME_TYPE_DIR&&
                it.getInt(1) and DocumentsContract.Document.FLAG_DIR_SUPPORTS_CREATE!=0
        }==true
    }.getOrDefault(false)
    fun tree(c:Context):Uri?=stored(c)?.takeIf{validTree(it)&&hasGrant(c,it)&&writable(c,it)}
    fun name(c:Context,doc:Uri,fallback:String)=runCatching{
        c.contentResolver.query(doc,arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),null,null,null)?.use{if(it.moveToFirst())it.getString(0) else null}
    }.getOrNull()?.takeIf{it.isNotBlank()}?:fallback
    fun location(c:Context,uri:Uri):String{
        val id=DocumentsContract.getTreeDocumentId(uri)
        val doc=DocumentsContract.buildDocumentUriUsingTree(uri,id)
        return ReportFolderPolicy.location(uri.authority.orEmpty(),id,name(c,doc,"Selected folder"))
    }
    fun status(c:Context):String{
        val saved=stored(c)
        val current=tree(c)
        return JSONObject().put("granted",current!=null).put("selected",saved!=null)
            .put("location",current?.let{location(c,it)}?:JSONObject.NULL).toString()
    }
    private fun release(c:Context,uri:Uri){
        c.contentResolver.persistedUriPermissions.filter{it.uri==uri}.forEach{p->
            val flags=(if(p.isReadPermission)Intent.FLAG_GRANT_READ_URI_PERMISSION else 0) or
                (if(p.isWritePermission)Intent.FLAG_GRANT_WRITE_URI_PERMISSION else 0)
            if(flags!=0)runCatching{c.contentResolver.releasePersistableUriPermission(uri,flags)}
        }
    }
    @Synchronized fun remember(c:Context,uri:Uri,flags:Int){
        require(validTree(uri)){"Select a writable folder, not a restricted storage root."}
        val grant=flags and (Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        require(grant==(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)){"Read and write folder access is required."}
        val old=stored(c)
        val already=hasGrant(c,uri)
        c.contentResolver.takePersistableUriPermission(uri,grant)
        try{
            require(hasGrant(c,uri)&&writable(c,uri)){"Folder cannot be written. Choose another folder."}
            check(prefs(c).edit().putString(KEY,uri.toString()).commit()){"Could not remember folder"}
        }catch(e:Exception){if(!already&&old!=uri)release(c,uri);throw e}
        if(old!=null&&old!=uri)release(c,old)
    }
    @Synchronized fun reset(c:Context){
        val old=stored(c)
        check(prefs(c).edit().remove(KEY).commit()){"Could not reset folder access"}
        if(old!=null)release(c,old)
    }
    fun filename(name:String,startedAt:Long,format:String,nonce:String=UUID.randomUUID().toString().take(8)):String{
        mime(format)
        val clean=name.trim().replace(Regex("[^\\p{L}\\p{N}_-]+"),"_").trim('_','-').take(48).ifBlank{"QTools"}
        val stamp=SimpleDateFormat("yyyyMMdd_HHmmss",Locale.US).format(Date(startedAt))
        return clean+"_"+stamp+"_"+nonce+"."+format
    }
    fun label(c:Context,item:JSONObject):String {
        val custom=item.optString("customName","").trim()
        if(custom.isNotEmpty()&&custom!="null")return custom
        val pkg=item.optString("packageName","QTools")
        return try{c.packageManager.getApplicationLabel(c.packageManager.getApplicationInfo(pkg,0)).toString()}catch(_:Exception){pkg}
    }
    fun save(c:Context,tree:Uri,file:File,item:JSONObject,format:String):String{
        require(validTree(tree)&&hasGrant(c,tree)&&writable(c,tree)){"Folder access unavailable. Select a writable folder again."}
        val resolver=c.contentResolver
        val parent=DocumentsContract.buildDocumentUriUsingTree(tree,DocumentsContract.getTreeDocumentId(tree))
        val name=filename(label(c,item),item.optLong("startedAt"),format)
        val doc=DocumentsContract.createDocument(resolver,parent,mime(format),name)?:error("Unable to create report. Check folder access and free space.")
        try {
            val out=resolver.openOutputStream(doc,"w")?:error("Unable to open report for writing")
            val bytes=out.use{dest->file.inputStream().use{src->src.copyTo(dest)}}
            check(bytes==file.length()){"Report copy incomplete"}
            val actual=LocalReports.name(c,doc,name)
            return JSONObject().put("uri",doc.toString()).put("name",actual).put("mime",mime(format)).put("path",location(c,tree)+"/"+actual).toString()
        }catch(e:Exception){try{DocumentsContract.deleteDocument(resolver,doc)}catch(_:Exception){};throw e}
    }
    fun openIntent(c:Context,raw:String,format:String):Intent{
        val root=tree(c)?:error("Folder access was revoked. Save again.")
        val uri=Uri.parse(raw)
        require(uri.scheme=="content" && uri.authority==root.authority && DocumentsContract.isTreeUri(uri) && DocumentsContract.isDocumentUri(c,uri) && DocumentsContract.getTreeDocumentId(uri)==DocumentsContract.getTreeDocumentId(root))
        val rootId=DocumentsContract.getTreeDocumentId(root)
        require(DocumentsContract.getDocumentId(uri)!=rootId){"Not a saved report"}
        if(root.authority==AUTH)require(DocumentsContract.getDocumentId(uri).startsWith(rootId+"/")){"Not a saved QTools report"}
        // DocumentsProvider enforces tree ancestry for opaque document IDs.
        c.contentResolver.openFileDescriptor(uri,"r")?.use{}?:error("Saved report no longer accessible")
        return Intent(Intent.ACTION_VIEW).setDataAndType(uri,mime(format)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
}
